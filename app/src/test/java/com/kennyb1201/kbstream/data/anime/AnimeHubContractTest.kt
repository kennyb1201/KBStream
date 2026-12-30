package com.kennyb1201.kbstream.data.anime

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The AniList/Kitsu layer as a whole (spec 2026-11-13).
 *
 * [AnimeHubRulesTest] covers the decisions; this covers what a JVM test cannot
 * run - the two HTTP readers, the hub's chain and cache, and the wiring into the
 * rails, the Detail header and Settings - plus the spec's hard invariants: v1 is
 * READ-ONLY (no token, no write) and no rail ever requires an anime account.
 */
class AnimeHubContractTest {

    private val hub by lazy { source(ANIME + "AnimeIdHub.kt") }
    private val aniList by lazy { source(ANIME + "AniListClient.kt") }
    private val kitsu by lazy { source(ANIME + "KitsuClient.kt") }
    private val legs by lazy { source(ANIME + "AnimeTrackerLegs.kt") }
    private val rules by lazy { source(ANIME + "AnimeTrackerRules.kt") }
    private val rail by lazy { source(HOME + "AnimeTrackerRail.kt") }

    // ── F1: the hub ──────────────────────────────────────────────────────

    @Test
    fun `the hub answers every id from one cached lookup per title`() {
        assertTrue(
            "one cached answer, including 'nobody knows this title'",
            hub.contains("identities[cacheKey]?.let { (_, cached) -> return cached }") &&
                hub.contains("identities[cacheKey] = System.currentTimeMillis() to identity")
        )
        assertTrue(
            "a failure is not remembered - a transient outage is not a verdict",
            hub.contains("// A failure is NOT remembered") && hub.contains("return AnimeIdentity()")
        )
        assertTrue(
            "keyed by the normalized title, so case and spacing cannot split one show",
            hub.contains(
                "private val identities = ConcurrentHashMap<String, Pair<Long, AnimeIdentity>>()"
            ) &&
                hub.contains("private const val MAX_IDENTITIES = 2_000") &&
                hub.contains("evictOldest(identities, { it.first }, MAX_IDENTITIES)") &&
                hub.contains("val normalized = normalizeAnimeTitle(showTitle)")
        )
        assertTrue(
            "AniList first, Kitsu second, Jikan last - the order the spec fixes",
            hub.indexOf("AniListClient.mediaByTitle") in 0 until
                hub.indexOf("KitsuClient.searchAnime(") &&
                hub.indexOf("KitsuClient.searchAnime(") in 0 until
                hub.indexOf("resolveMalIdViaJikan")
        )
        assertTrue(
            "the Jikan fallback only runs when the MAL id is still missing",
            hub.contains("if (malId == null) {") &&
                hub.substringAfter("// 3. Jikan by title").contains("resolveMalIdViaJikan(showTitle)")
        )
        assertTrue(
            "a result is accepted only on a title match, from whichever names it carries",
            hub.contains("animeTitleMatches(") &&
                hub.contains("names?.optString(\"romaji\")") &&
                hub.contains("names?.optString(\"english\")")
        )
        assertTrue(
            "Kitsu's mappings fill only the ids AniList left open, never overwrite one",
            hub.contains("if (malId == null || anilistId == null)") &&
                hub.contains("mappings[\"myanimelist/anime\"]") &&
                hub.contains("mappings[\"anilist/anime\"]")
        )
        assertTrue(
            "F3's two facts come out of the same Media query - no second AniList call",
            hub.contains("averageScore = media.optInt(\"averageScore\", 0)") &&
                hub.contains("media.optJSONObject(\"nextAiringEpisode\")")
        )
    }

    // ── The clients: endpoint, headers, rate limits ──────────────────────

    @Test
    fun `AniList is a GraphQL POST on the documented endpoint, planned at 30 a minute`() {
        assertTrue(aniList.contains("const val GRAPHQL_URL = \"https://graphql.anilist.co\""))
        assertTrue(
            "POST with the query and variables, as the API documents",
            aniList.contains(".post(body.toRequestBody(JSON_MEDIA_TYPE))") &&
                aniList.contains(".put(\"query\", query)") &&
                aniList.contains(".put(\"variables\", variables)")
        )
        assertTrue(
            "the live 30-a-minute ceiling, not the documented 90",
            aniList.contains("const val MAX_REQUESTS_PER_MINUTE = 30") &&
                aniList.contains("if (recentRequestsMs.size < MAX_REQUESTS_PER_MINUTE)")
        )
        assertTrue(
            "a 429 parks the leg for Retry-After instead of retrying inside the window",
            aniList.contains("if (response.code == 429)") &&
                aniList.contains("park(response.header(\"Retry-After\"))")
        )
        assertTrue(
            "one User-Agent, naming the app and the build",
            aniList.contains("const val USER_AGENT = \"KBStream/\" + BuildConfig.VERSION_NAME") &&
                aniList.contains(".header(\"User-Agent\", USER_AGENT)")
        )
    }

    @Test
    fun `Kitsu reads on kitsu app, one request a second, with the anime included`() {
        assertTrue(
            // The literal moved into KitsuConfig so the WRITE rules can be
            // tested without OkHttp (2026-11-13 phase 2); the read client points
            // back at it, so there is still exactly one host string.
            "the API's current host - kitsu.io only still answers, it did not stay",
            kitsu.contains("const val BASE_URL = com.kennyb1201.kbstream.data.kitsu.KitsuConfig.API_BASE") &&
                !kitsu.contains("https://kitsu.io") &&
                source("com/kennyb1201/kbstream/data/kitsu/KitsuConfig.kt")
                    .contains("const val API_BASE = \"https://kitsu.app/api/edge\"")
        )
        assertTrue(
            "JSON:API's media type is named",
            kitsu.contains(".header(\"Accept\", \"application/vnd.api+json\")")
        )
        assertTrue(
            "no published ceiling is treated as unspecified: one a second, page limit 20",
            kitsu.contains("private const val MIN_SPACING_MS = 1_000L") &&
                kitsu.contains("const val PAGE_LIMIT = 20")
        )
        assertTrue(
            "the mapping graph is what Kitsu is here for",
            kitsu.contains("/mappings") && kitsu.contains("attributes.optString(\"externalSite\")")
        )
        assertTrue(
            "a library read brings its anime in the same response",
            kitsu.contains("&include=anime")
        )
        assertTrue(
            "and every Kitsu read is a GET - no write surface exists in v1",
            kitsu.contains(".get()") && !kitsu.contains(".post(") && !kitsu.contains(".put(")
        )
    }

    // ── F2: the legs ─────────────────────────────────────────────────────

    @Test
    fun `no username is dormant, a private list is unreadable, a failure is failed`() {
        assertTrue(
            "an empty username never reaches the network",
            legs.windowed("if (name.isEmpty()) return AnimeTrackerRead.NotConfigured".length)
                .count { it == "if (name.isEmpty()) return AnimeTrackerRead.NotConfigured" } == 2
        )
        assertTrue(
            "a private or unknown list is reported as unreadable, not as an empty list",
            legs.contains("AnimeTrackerRead.Unreadable(\"AniList returned no lists for '\$name'\")") &&
                legs.contains("AnimeTrackerRead.Unreadable(\"Kitsu has no user named '\$name'\")")
        )
        assertTrue(
            "a transport error is a failure, so the leg keeps its previous cards",
            legs.contains("return AnimeTrackerRead.Failed(error)")
        )
        assertTrue(
            "AniList's status is read from the entry, falling back to the list it sits in",
            legs.contains("aniListStatus(entry.optString(\"status\").ifBlank { listStatus })")
        )
        assertTrue(
            "Kitsu is read to a NAMED page budget, finishing early on the last page" +
                " (spec 2026-11-29, audit G14: the old two-page cut bounded the unfiltered" +
                " feed, so the filter ran on 40 mixed rows)",
            legs.contains("maxPages: Int = KitsuSliceRules.FAST_MAX_PAGES") &&
                !legs.contains("KITSU_MAX_PAGES") &&
                legs.contains("if (complete) break")
        )
    }

    @Test
    fun `the TMDB join is an exact title match and an absolute progress walk`() {
        assertTrue(
            "a near miss is no card at all",
            rules.contains("return wanted.contains(found)") &&
                !rules.contains("startsWith(") &&
                !rules.contains("contains(found, ignoreCase")
        )
        assertTrue(
            "specials are excluded from the absolute count",
            rules.contains("seasonEpisodeCounts.filter { it.first > 0 && it.second > 0 }")
        )
        assertTrue(
            "the rail bridge is shared by Home and the calendar, not duplicated",
            rail.contains("suspend fun parentIdFor(") &&
                rail.contains("suspend fun watchedPairs(") &&
                rail.contains("animeTmdbTitleMatch(") &&
                rail.contains("animeWatchedEpisodes(progress, counts)")
        )
        assertTrue(
            "and it remembers 'no match' too, so a rail rebuild does not re-search",
            rail.contains("private val parentIdCache = HashMap<String, String?>()") &&
                rail.contains("if (parentIdCache.containsKey(key))")
        )
    }

    @Test
    fun `both legs arrive in their own slot, after the trackers, and never gate them`() {
        val arrivals = source(HOME + "ContinueWatchingArrivals.kt")
        val upNext = source(HOME + "HomeUpNext.kt")
        val home = source(HOME + "HomeViewModel.kt")

        assertTrue(
            "two slots: one service answering must not erase the other's cards",
            arrivals.contains("\n    ANILIST") && arrivals.contains("\n    KITSU") &&
                arrivals.contains("ResumeSource.ANILIST -> TrackerFeed.ANILIST") &&
                arrivals.contains("ResumeSource.KITSU -> TrackerFeed.KITSU")
        )
        assertTrue(
            "and they merge last, behind every tracker the app already had",
            arrivals.substringAfter("MERGE_ORDER").indexOf("TrackerFeed.ANILIST") >
                arrivals.substringAfter("MERGE_ORDER").indexOf("TrackerFeed.BINGECAT")
        )
        assertTrue(
            "both are Continue Watching sources, so a card can name where it came from",
            upNext.contains("\n    ANILIST") && upNext.contains("\n    KITSU")
        )
        assertTrue(
            "the leg's three-way answer: cleared, kept, replaced",
            upNext.contains("data object NotConfigured : AnimeNextUpResult") &&
                upNext.contains("data class Failed(val error: Throwable) : AnimeNextUpResult")
        )
        assertTrue(
            "Home reads both legs, and not one of them is required",
            home.contains("AnimeTrackerLegs.readAniList(") &&
                home.contains("AnimeTrackerLegs.readKitsu(") &&
                home.contains("AnimeNextUpResult.NotConfigured ->") &&
                home.contains("arrivals.arrive(TrackerFeed.ANILIST, result.items, passProfileId)") &&
                home.contains("arrivals.arrive(TrackerFeed.KITSU, result.items, passProfileId)")
        )
        assertTrue(
            "the caught-up half joins the same union, failing soft",
            home.contains("AnimeTrackerRail.caughtUpCandidates(") &&
                home.contains("trackers = mdbList + trakt + bingecat + anime")
        )
        assertTrue(
            "and the calendar carries the same shows",
            source(LIBRARY + "LibraryCalendarViewModel.kt").contains("animeCaughtUp +")
        )
        assertTrue(
            "a finished anime is the caught-up rule; a current one is Continue Watching's " +
                "AND, since spec 2026-11-29, Upcoming's for its next unaired episode",
            rail.contains("entry.status == AnimeTrackerStatus.COMPLETED && entry.progress > 0") &&
                home.contains("entry.status == AnimeTrackerStatus.IN_PROGRESS && entry.progress > 0") &&
                rail.contains("entry.status == AnimeTrackerStatus.IN_PROGRESS && entry.progress > 0")
        )
    }

    // ── F3: the Detail header ────────────────────────────────────────────

    @Test
    fun `an anime Detail shows the AniList score and next airing, and a live-action one neither`() {
        val screen = source(DETAIL + "DetailScreen.kt")
        val viewModel = source(DETAIL + "DetailViewModel.kt")

        assertTrue(
            "the screen labels the community score, so it is never read as TMDB's",
            screen.contains("aniListScoreLabel(") && screen.contains("aniListNextAiringLabel(")
        )
        assertTrue(
            "both read the one identity the Detail already resolved",
            viewModel.contains("AnimeIdHub.resolve(") &&
                screen.contains("animeIdentity")
        )
        assertTrue(
            "TMDB's next episode wins when it exists - one line, never two",
            source(ANIME + "AnimeDetailFacts.kt").contains("tmdbHasNextEpisode")
        )
        assertTrue(
            "the hub only runs for the Animation genre - no live-action title pays for it",
            viewModel.contains("loadAnimeThemes(") &&
                source(ANIME + "AnimeDetailFacts.kt").contains("aniListScoreLabel")
        )
    }

    // ── Settings, and the read-only invariant ────────────────────────────

    @Test
    fun `Settings has a row per service, saying what it reads and what a private list does`() {
        // The two rows moved into the shared block both Settings surfaces render
        // (spec 2026-11-13: the phone needed the same rows), so the pins follow
        // them there - the row, its label and its dialog are the same code.
        val settings = source(SETTINGS + "AnimeTrackerRows.kt")
        val dialog = source(SETTINGS + "AnimeTrackerRows.kt")
        val prefs = source("com/kennyb1201/kbstream/data/settings/AppPreferences.kt")

        assertTrue(
            "two rows, next to the other trackers",
            settings.contains("animeTrackerRowLabel(\"AniList\"") &&
                settings.contains("animeTrackerRowLabel(\"Kitsu\"")
        )
        assertTrue(
            "each opens a dialog that saves the public username to its preference",
            settings.contains("AniListConnectDialog(") &&
                settings.contains("KitsuConnectDialog(") &&
                settings.contains("AppPreferences.setAniListUsername(context, username)") &&
                settings.contains("AppPreferences.setKitsuUsername(context, username)")
        )
        assertTrue(
            "the usernames live with the other tracker settings",
            prefs.contains("KEY_ANILIST_USERNAME") && prefs.contains("KEY_KITSU_USERNAME")
        )
        assertTrue(
            "the row says public list only, and connected reads including private",
            dialog.contains("animeTrackerDescription(") &&
                dialog.contains("R.string.anime_row_public_empty") &&
                dialog.contains("R.string.anime_row_public_reading") &&
                dialog.contains("R.string.anime_anilist_row_connected") &&
                dialog.contains("R.string.anime_kitsu_row_connected")
        )
        assertTrue(
            "disconnecting is one clear, and it removes the leg",
            source(SETTINGS + "AniListConnectDialog.kt").contains("onSaveUsername(null)") &&
                source(SETTINGS + "AniListConnectDialog.kt").contains("AnimeUsernameActions(") &&
                source(SETTINGS + "AnimeUsernameActions.kt").contains("const val CLEAR_LABEL = \"CLEAR\"")
        )
    }

    @Test
    fun `the readers stay tokenless and only the write client carries a token`() {
        // Phase 1's READ-ONLY invariant, kept for everything phase 2 did not have
        // to change: the hub, the Kitsu reader, the legs, the pure rules and the
        // rail still carry no credential at all. Phase 2 adds exactly one place
        // that does, and it is pinned below rather than allowed to spread.
        listOf(hub, legs, rules, rail).forEachIndexed { index, layer ->
            listOf(
                "Authorization",
                "Bearer",
                "access_token",
                "refresh_token",
                "client_secret",
                "api_key",
                "apiKey"
            ).forEach { forbidden ->
                assertFalse(
                    "layer $index still has no credential: $forbidden appears in it",
                    layer.contains(forbidden)
                )
            }
        }

        assertTrue(
            "Kitsu carries a token only for connected own-list reads; public reads stay tokenless",
            kitsu.contains("accessToken: String? = null") &&
                kitsu.contains("if (!accessToken.isNullOrBlank()) {")
        )
        assertTrue(
            "the one authenticated request is AniList's mutation POST, with the token in a header",
            aniList.contains("header(\"Authorization\", \"Bearer \$accessToken\")")
        )
        assertFalse(
            "no client secret is compiled in, sent or named anywhere in the layer",
            aniList.contains("client_secret")
        )
        assertTrue(
            "AniList's POSTs are the public read and the authenticated mutation, nothing else",
            aniList.windowed(".post(".length).count { it == ".post(" } == 2
        )
        assertTrue(
            "and the settings copy names username-only as public only",
            source(SETTINGS + "AniListConnectDialog.kt")
                .contains("R.string.anilist_dialog_disconnected")
        )
    }

    // ── A current anime reaches Upcoming and the calendar (2026-11-29) ───

    /**
     * The 2026-11-13 spec's S2/S3 promised a CURRENT anime's next unaired episode
     * in Upcoming and the calendar, and it never arrived: the rail's only
     * candidate function filtered COMPLETED, the card builder re-checked
     * caught-up-ness (an in-progress show fails that by definition), and the
     * calendar's priority set carried COMPLETED anime only.
     *
     * This pins the exception end to end: a second candidate function that flags
     * its entries, the ONE gate that reads the flag, the dual-list read from one
     * HTTP answer, and the calendar's priority membership. Every other source,
     * and COMPLETED anime, keeps the caught-up rule.
     */
    @Test
    fun `an in-progress anime reaches Upcoming and the calendar`() {
        val home = source(HOME + "HomeViewModel.kt")
        val calendar = source(LIBRARY + "LibraryCalendarViewModel.kt")
        val caughtUpRules = source(HOME + "UpcomingCaughtUp.kt")

        assertTrue(
            "the rail has an in-progress candidate function, filtered exactly as the CW leg is",
            rail.contains("suspend fun inProgressCandidates(") &&
                rail.contains(
                    "entry.status == AnimeTrackerStatus.IN_PROGRESS && entry.progress > 0"
                )
        )

        val caughtUpBody =
            rail.substring(
                rail.indexOf("suspend fun caughtUpCandidates("),
                // The next function's doc, so the slice is this function's own text.
                rail.indexOf("The Upcoming candidates an anime leg's IN-PROGRESS entries prove")
            )
        assertFalse(
            "and the caught-up list never flags a candidate - it skips the gate by status alone",
            caughtUpBody
                .substring(caughtUpBody.lastIndexOf("CaughtUpShowCandidate("))
                .contains("inProgress")
        )

        assertTrue(
            "the candidate carries the flag, defaulted so every other source is unchanged",
            caughtUpRules.contains("val inProgress: Boolean = false") &&
                caughtUpRules.indexOf("val fromTracker: Boolean = false") <
                caughtUpRules.indexOf("val inProgress: Boolean = false")
        )
        assertTrue(
            "with its own cap, so a long completed list cannot starve the in-progress one",
            caughtUpRules.contains("internal const val MAX_ANIME_IN_PROGRESS_CANDIDATES =")
        )

        val legStart = home.indexOf("private suspend fun loadAnimeCaughtUpCandidates(")
        assertTrue("Home's anime leg is missing", legStart >= 0)
        val leg =
            home.substring(
                legStart,
                home.indexOf("\n    private suspend fun loadBingeCatUpNextItems(", legStart)
            )
        val malReadAt = leg.indexOf("\"mal\" to suspend {")
        val inProgressAt = leg.indexOf("AnimeTrackerRail.inProgressCandidates(")
        assertTrue(
            "Home derives both lists from one read, not a second HTTP call per service",
            malReadAt >= 0 && inProgressAt > malReadAt &&
                Regex("\"mal\" to suspend").findAll(leg).count() == 1
        )
        assertFalse(
            "and no source is held back from the in-progress fold (2026-11-30: the MAL " +
                "guard is lifted - its watching entries are IN_PROGRESS, and its writes " +
                "were already wired when the guard was written)",
            leg.contains("if (source != \"mal\")") ||
                leg.contains("if (source == \"mal\")")
        )
        assertTrue(
            "so every leg's entries reach it, tagged with the loop's own source",
            leg.indexOf("AnimeTrackerRail.inProgressCandidates(") in 0 until
                leg.indexOf("return candidates") &&
                leg.substringAfter("AnimeTrackerRail.inProgressCandidates(")
                    .substringBefore(")")
                    .contains("source = source,")
        )

        val cardStart = home.indexOf("private suspend fun buildCaughtUpUpcomingCard(")
        assertTrue("the card builder is missing", cardStart >= 0)
        val card = home.substring(cardStart, home.indexOf("val title =", cardStart))
        assertTrue(
            "the builder lets a flagged candidate past the caught-up gate, and only it",
            card.contains("candidate.inProgress ||")
        )
        assertTrue(
            "every other candidate still goes through the gate",
            card.contains("LocalSeriesProgress.isCaughtUpOnLastAired(")
        )
        assertTrue(
            "and the air check still refuses an episode that aired or was already watched",
            card.contains("nextAirStillUpcoming(")
        )

        assertTrue(
            "the calendar has its own in-progress read",
            calendar.contains("private suspend fun animeInProgressCandidates(")
        )
        // Batch G2: the three anime reads live once in the shared per-build
        // loader, with the in-progress fold consuming their cached answers.
        val calendarReadStart = calendar.indexOf("private suspend fun loadCalendarAnimeReads(")
        val calendarReadEnd =
            calendar.indexOf(
                "private suspend fun ",
                calendarReadStart + "private suspend fun ".length
            )
        val calendarRead =
            if (calendarReadEnd > calendarReadStart) {
                calendar.substring(calendarReadStart, calendarReadEnd)
            } else {
                calendar.substring(calendarReadStart)
            }
        assertTrue(
            "reading all three anime legs",
            calendarRead.contains("\"anilist\" to suspend {") &&
                calendarRead.contains("\"kitsu\" to suspend {") &&
                calendarRead.contains("\"mal\" to suspend {")
        )
        assertTrue(
            "and the MAL read is the same account-gated list read Home folds - no new " +
                "endpoint, no new field (2026-11-30)",
            calendarRead.contains("MalLegs.readMyList(getApplication())")
        )

        val priorityStart = calendar.indexOf("val caughtUp = caughtUpPriorityShows(")
        val priority =
            calendar.substring(priorityStart, calendar.indexOf("val simklPriority =", priorityStart))
        assertTrue(
            "the priority set carries in-progress anime beside the caught-up half",
            priority.contains("animeInProgressCandidates(") &&
                priority.contains("animeCaughtUp +")
        )
    }

    // ── MAL joins the in-progress fold (2026-11-30) ──────────────────────

    /**
     * The 2026-11-29 G1 spec wrote `source != "mal"` around the in-progress
     * fold, on the belief that MAL's writes were unwired. That was already wrong
     * at its own tip, and G1's revision note said lifting it was an open decision.
     * This pins the decision: MAL's watching entries are IN_PROGRESS like AniList's
     * and Kitsu's, so they fold in on Home and on the calendar.
     */
    @Test
    fun `MAL's watching entries join the in-progress fold on both surfaces`() {
        val home = source(HOME + "HomeViewModel.kt")
        val calendar = source(LIBRARY + "LibraryCalendarViewModel.kt")

        assertFalse(
            "F1: the guard is gone from Home, not merely renamed",
            home.contains("if (source != \"mal\")") ||
                home.contains("// Not for MAL")
        )
        assertTrue(
            "F3: the calendar's in-progress half reads MAL beside the other two",
            calendar.contains("\"mal\" to suspend {") &&
                calendar.contains("MalLegs.readMyList(getApplication())")
        )
        assertTrue(
            "the fold names all three sources in its own doc, so the scope is not " +
                "re-litigated by the next reader",
            rail.contains("A CURRENT AniList / Kitsu / MAL entry means")
        )
        assertTrue(
            "and the status doc stays source-neutral - it never named a service",
            source(ANIME + "AnimeTrackerModel.kt")
                .contains("Being watched now: a Continue Watching candidate")
        )

        val inProgressStart = rail.indexOf("suspend fun inProgressCandidates(")
        assertTrue("the in-progress fold is missing", inProgressStart >= 0)
        // This function's own text: the test hook's doc is the next thing after it.
        val inProgress = rail.substring(inProgressStart).substringBefore("/** Test hook")
        assertTrue(
            "the cheap gate runs before any I/O and before any source is considered: " +
                "a MAL watching entry at progress 0 proves nothing, like any other",
            inProgress.indexOf(
                "entry.status == AnimeTrackerStatus.IN_PROGRESS && entry.progress > 0"
            ) in 0 until inProgress.indexOf("parentIdFor(tmdb, entry.titles)")
        )
        assertTrue(
            "and the two halves stay disjoint by status, so a MAL completed entry can " +
                "only reach the caught-up half",
            rail.contains("entry.status == AnimeTrackerStatus.COMPLETED && entry.progress > 0") &&
                !inProgress.contains("AnimeTrackerStatus.COMPLETED")
        )
        assertTrue(
            "Batch F1: MAL joins the same uncapped in-progress fold and still pays the " +
                "watched-pair walk per admitted show",
            !inProgress.contains("out.size >= max") &&
                !inProgress.contains("attemptBudget") &&
                inProgress.contains("watchedPairs(tmdb, parentId, entry.progress)") &&
                inProgress.contains("for (entry in watching)")
        )
    }

    // ── F3/F4: the legs dedupe before their caps (spec 2026-11-29) ────────

    @Test
    fun `the anime leg caps admitted shows, after the resolve`() {
        val caughtUpRules = source(HOME + "UpcomingCaughtUp.kt")
        val leg = rail
            .substringAfter("suspend fun caughtUpCandidates(")
            .substringBefore("suspend fun inProgressCandidates(")

        assertFalse(
            "the cap must not be spent on entries BEFORE the TMDB join: an " +
                "unresolvable anime in the first 25 no longer blocks the rest",
            leg.contains(".take(max)")
        )
        assertTrue(
            "the resolve runs first, and the admission count is what the cap bounds",
            leg.contains("if (out.size >= max || attempts >= attemptBudget) break") &&
                leg.contains("val attemptBudget = max * 2")
        )
        assertTrue(
            "the scan is bounded at twice the cap, so a long unresolvable list is " +
                "not walked",
            leg.contains("var attempts = 0") && leg.contains("attempts += 1")
        )
        assertTrue(
            "a known show is skipped after the title join but before the detail walk",
            leg.indexOf("parentIdFor(tmdb, entry.titles)") in 0 until
                leg.indexOf("identity in known") &&
                leg.indexOf("identity in known") in 0 until
                leg.indexOf("watchedPairs(tmdb, parentId, entry.progress)")
        )
        assertTrue(
            "and this call's own admissions join the set, so one show is admitted once",
            leg.contains("admitted += identity") &&
                leg.contains("identity in known || identity in admitted")
        )
        assertTrue(
            "a zero cap does no work at all",
            leg.contains("if (max <= 0) return emptyList()")
        )

        // The in-progress half caps on the SAME side of the join. Left taking
        // before it, the two halves of one file would disagree, and a CURRENT
        // list - the long list on a heavy account - would starve.
        val inProgress =
            rail
                .substringAfter("suspend fun inProgressCandidates(")
                .substringBefore("/** Test hook")

        assertFalse(
            "the in-progress half must not spend slots before the TMDB join either",
            inProgress.contains(".take(max)")
        )
        assertFalse(
            "Batch F1: no fixed 25/service cap remains on the in-progress half",
            inProgress.contains("out.size >= max") ||
                inProgress.contains("attemptBudget") ||
                inProgress.contains("if (max <= 0)")
        )
        assertTrue(
            "and the constant is the uncapped sentinel, not 25",
            caughtUpRules.contains("internal const val MAX_ANIME_IN_PROGRESS_CANDIDATES =") &&
                !caughtUpRules.contains("internal const val MAX_ANIME_IN_PROGRESS_CANDIDATES =\n    25")
        )
    }

    @Test
    fun `a covered anime still contributes its episode pairs`() {
        val leg = rail
            .substringAfter("suspend fun caughtUpCandidates(")
            .substringBefore("suspend fun inProgressCandidates(")

        assertTrue(
            "a show an earlier leg proved still yields its pairs as EVIDENCE " +
                "(spec 2026-11-29, G2): the skip saved a slot, and dropping the " +
                "pairs with it shadowed a finale only this service recorded",
            rail.contains("knownEvidence: MutableCollection<CaughtUpShowCandidate>? = null") &&
                leg.contains("identity in known && admitted.add(identity)") &&
                leg.contains("knownEvidence +=")
        )
        assertTrue(
            "and it is opt-in, so the Library calendar's shared walk keeps its " +
                "admit-or-drop list",
            leg.contains("if (knownEvidence != null && identity in known") &&
                leg.contains("return out") &&
                leg.contains("if (out.size >= max || attempts >= attemptBudget) break") &&
                !rail.substringAfter("suspend fun caughtUpCandidates(")
                    .substringBefore("suspend fun inProgressCandidates(")
                    .contains("return out + evidence")
        )
        assertTrue(
            "and Home is the caller that asks for it",
            source(HOME + "HomeViewModel.kt")
                .contains("knownEvidence = knownEvidence")
        )
    }

    @Test
    fun `every leg skips what the legs before it already admitted`() {
        val home = source(HOME + "HomeViewModel.kt")
        val legs = home
            .substringAfter("private suspend fun loadLocalCaughtUpCandidates()")
            .substringBefore("return mergeCaughtUpCandidates(")

        assertTrue(
            "Trakt skips local + MDBList",
            legs.contains("known = upNextIdentities(local + mdbList)")
        )
        assertTrue(
            "BingeCat skips local + MDBList + Trakt",
            legs.contains("known = upNextIdentities(local + mdbList + trakt)")
        )
        assertTrue(
            "and the anime legs skip all four",
            legs.contains("known = upNextIdentities(local + mdbList + trakt + bingecat)")
        )
        assertTrue(
            "the leg order is unchanged: local, MDBList, Trakt, BingeCat, anime",
            legs.indexOf("mdbListCaughtUpCandidates(") in 0 until
                legs.indexOf("traktCaughtUpCandidates(") &&
                legs.indexOf("traktCaughtUpCandidates(") in 0 until
                legs.indexOf("bingeCatCaughtUpCandidates(") &&
                legs.indexOf("bingeCatCaughtUpCandidates(") in 0 until
                legs.indexOf("loadAnimeCaughtUpCandidates(")
        )
        assertTrue(
            "the three anime reads accumulate into each other, AniList to Kitsu to MAL",
            home.contains("val admitted = known.toMutableSet()") &&
                home.contains("known = admitted") &&
                home.contains("admitted += upNextIdentities(caughtUp)")
        )

        val calendar = source(LIBRARY + "LibraryCalendarViewModel.kt")
        // Whitespace-flattened: the calendar wraps its arguments.
        val flatCalendar = calendar.replace(Regex("\\s+"), " ")
        assertTrue(
            "the calendar's Trakt leg skips local + MDBList",
            flatCalendar.contains("known = upNextIdentities(localCaughtUp + mdbListCaughtUp) )")
        )
        assertTrue(
            "its BingeCat leg skips those and Trakt",
            flatCalendar.contains(
                "known = upNextIdentities( localCaughtUp + mdbListCaughtUp + traktCaughtUp )"
            )
        )
        assertTrue(
            "and its anime legs skip all four, in the same order",
            flatCalendar.contains(
                "localCaughtUp + mdbListCaughtUp + traktCaughtUp + bingeCatCaughtUp"
            )
        )
        val calendarPriority = calendar
            .substringAfter("val caughtUp = caughtUpPriorityShows(")
            .substringBefore("val simklPriority =")
        assertTrue(
            "the anime leg is computed after every tracker leg, so it can see them all",
            calendar.indexOf("val animeCaughtUp = animeCaughtUpCandidates(") in 0 until
                calendar.indexOf("val caughtUp = caughtUpPriorityShows(")
        )
        assertTrue(
            "and still placed first, so priority order does not move",
            calendarPriority.indexOf("animeInProgressCandidates(") in 0 until
                calendarPriority.indexOf("localCaughtUp +")
        )
    }

    // ── helpers ──────────────────────────────────────────────────────────

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    val file = File(candidate, relative)
                    assertTrue("source missing: $file", file.isFile)
                    return file.readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private companion object {
        const val ROOT = "com/kennyb1201/kbstream/"
        const val ANIME = ROOT + "data/anime/"
        const val HOME = ROOT + "ui/home/"
        const val DETAIL = ROOT + "ui/detail/"
        const val SETTINGS = ROOT + "ui/settings/"
        const val LIBRARY = ROOT + "ui/library/"
    }
}
