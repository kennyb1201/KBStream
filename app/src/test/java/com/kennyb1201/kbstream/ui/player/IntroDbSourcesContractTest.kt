package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SkipDB and AniSkip in the skip-source chain (spec 2026-11-13).
 *
 * The chain's decisions are unit-tested in [IntroDbChainRulesTest]; this covers
 * the parts a JVM test cannot run - the OkHttp readers, the order the sources are
 * asked in, and the wiring into the three engines - plus the one hard rule the
 * spec makes about AniSkip: it is button-only.
 *
 * Read-only by design: no submission endpoints, no API keys, and nothing sent
 * anywhere but a query.
 */
class IntroDbSourcesContractTest {

    private val helpers by lazy { source(HELPERS) }
    private val chainRules by lazy { source(CHAIN_RULES) }
    private val model by lazy { source(MODEL) }
    private val autoSkip by lazy { source(AUTO_SKIP) }

    // ── F1: SkipDB ───────────────────────────────────────────────────────

    @Test
    fun `SkipDB's outro is the credits block and its segments are read as stamps`() {
        val reader = helpers.substringAfter("internal fun readSkipDbSegments(")
            .substringBefore("internal suspend fun fetchAniSkipStamps(")

        assertTrue(
            "the four documented keys, and nothing per-type",
            reader.contains("""one("intro", IntroDbMarkerType.Intro)""") &&
                reader.contains("""one("recap", IntroDbMarkerType.Recap)""") &&
                reader.contains("""one("outro", IntroDbMarkerType.Credits)""") &&
                reader.contains("""one("preview", IntroDbMarkerType.Preview)""")
        )
        assertTrue(
            "a null segment is the normal answer, not an error",
            reader.contains("""root.optJSONObject("segments") ?: return emptyList()""")
        )
        assertTrue(
            "and every row carries SkipDB as its source",
            reader.contains("readIntroDbStamp(type, IntroDbSource.SkipDb)")
        )
        assertTrue(
            "the existing row reader does the parsing, so start_ms/end_ms/confidence " +
                "behave exactly as they do for the other two sources",
            helpers.contains("internal fun JSONObject.readIntroDbStamp(") &&
                helpers.contains("""readMillisField(this, "end_ms")""")
        )
    }

    @Test
    fun `SkipDB is queried once per lookup, only for an IMDb id, and never with a key`() {
        val fetcher = helpers.substringAfter("internal suspend fun fetchSkipDbStamps(")
            .substringBefore("internal fun readSkipDbSegments(")

        assertTrue(
            "one call answers every type",
            fetcher.contains("fetchIntroDbJson(skipDbSegmentsUrl(parentId, season, episode, durationMs))")
        )
        assertTrue(
            "a non-IMDb id skips the leg entirely instead of asking a service that cannot answer",
            fetcher.contains("if (!isSkipDbImdbId(parentId)) return emptyList()")
        )
        assertTrue(
            "no data on any failure - no retry, no throw",
            fetcher.contains("?: return emptyList()")
        )
        assertTrue(
            "the URL builder pins adjust=conservative and omits type",
            chainRules.contains("""add("adjust=conservative")""") &&
                !chainRules.substringAfter("internal fun skipDbSegmentsUrl(")
                    .substringBefore("internal fun aniSkipTimesUrl(")
                    .contains("""add("type=""")
        )
    }

    // ── F2: AniSkip ──────────────────────────────────────────────────────

    @Test
    fun `AniSkip's seconds become milliseconds, once`() {
        val reader = helpers.substringAfter("private fun readAniSkipResult(")
            .substringBefore("internal suspend fun resolveMalId(")

        assertTrue(
            "the one unit change in the chain is called out where it happens",
            reader.contains("// Seconds in, milliseconds out") &&
                reader.contains("""readSecondsField(interval, "startTime")""") &&
                reader.contains("""readSecondsField(interval, "endTime")""")
        )
        assertTrue(
            "and readSecondsField is what multiplies",
            helpers.contains("is Number -> (raw.toDouble() * 1_000.0).toLong()")
        )
        assertTrue(
            "the three usable types, with the mixed variants, and nothing else",
            reader.contains(""""op", "mixed-op" -> IntroDbMarkerType.Intro""") &&
                reader.contains(""""ed", "mixed-ed" -> IntroDbMarkerType.Credits""") &&
                reader.contains(""""recap" -> IntroDbMarkerType.Recap""") &&
                reader.contains("else -> return null")
        )
        assertTrue(
            "no confidence is invented: AniSkip reports none",
            reader.contains("confidence = null") &&
                reader.contains("source = IntroDbSource.AniSkip")
        )
    }

    @Test
    fun `the MAL id comes from the anime ID hub, not a Jikan-only search`() {
        // Spec 2026-11-13 F1: Jikan is the hub's LAST resort now. The chain
        // keeps asking for a MAL id here, and gets the hub's answer.
        val resolver = helpers.substringAfter("internal suspend fun resolveMalId(")

        assertTrue(
            "the intro-skip leg asks the hub",
            resolver.contains("AnimeIdHub.resolve(") &&
                resolver.contains(".malId") &&
                helpers.contains("import com.kennyb1201.kbstream.data.anime.AnimeIdHub")
        )
        assertFalse(
            "and no longer carries its own Jikan reader",
            helpers.contains("internal fun readJikanMalId(")
        )
    }

    @Test
    fun `the hub is one cached answer per title, and a failure is not cached`() {
        val hub = source(HUB)

        assertTrue(
            "a remembered answer - including 'no service knows this' - is reused",
            hub.contains("identities[cacheKey]?.let { (_, cached) -> return cached }")
        )
        assertTrue(
            "a failure returns without storing anything, so the next reader retries",
            hub.contains("return AnimeIdentity()") &&
                hub.contains("// A failure is NOT remembered")
        )
        assertTrue(
            "keyed by the normalized title, so case and spacing cannot split it",
            hub.contains(
                "private val identities = ConcurrentHashMap<String, Pair<Long, AnimeIdentity>>()"
            ) &&
                hub.contains("normalizeAnimeTitle(showTitle)")
        )
        assertTrue(
            "AniList first, Kitsu second, Jikan last",
            hub.indexOf("AniListClient.mediaByTitle") in 0 until
                hub.indexOf("KitsuClient.searchAnime(") &&
                hub.indexOf("KitsuClient.searchAnime(") in 0 until
                hub.indexOf("resolveMalIdViaJikan")
        )
        assertTrue(
            "Kitsu fills whichever of the two ids AniList left open",
            hub.contains("""mappings["myanimelist/anime"]""") &&
                hub.contains("""mappings["anilist/anime"]""")
        )
    }

    @Test
    fun `AniSkip is never asked about a movie and never without a title`() {
        val fetcher = helpers.substringAfter("internal suspend fun fetchAniSkipStamps(")
            .substringBefore("internal fun readAniSkipResults(")

        assertTrue(
            "an episode is required: the endpoint is episode-addressed",
            fetcher.contains("val episodeNumber = episode ?: return emptyList()")
        )
        assertTrue(
            "and the MAL resolution needs a title",
            fetcher.contains("val malId = resolveMalId(showTitle) ?: return emptyList()")
        )
        val chain = helpers.substringAfter("internal suspend fun fetchIntroDbStamps(")
            .substringBefore("internal suspend fun fetchSkipDbStamps(")
        assertTrue(
            "the chain only reaches it for TV episodes",
            chain.contains("if (hasEpisode && episodeNumber != null) {")
        )
        assertFalse(
            "a movie is never given an invented episode number",
            chain.contains("episode ?: 1")
        )
    }

    // ── The chain itself ─────────────────────────────────────────────────

    @Test
    fun `the five sources are asked in the documented order, with early exit`() {
        val chain = helpers.substringAfter("internal suspend fun fetchIntroDbChain(")
            .substringBefore("internal suspend fun fetchSkipDbStamps(")

        val introDbAppAt = chain.indexOf("https://api.introdb.app/segments?")
        val theIntroDbAt = chain.indexOf("INTRO_DB_MEDIA_URL")
        val skipDbAt = chain.indexOf("fetchSkipDbLeg(")
        val aniSkipAt = chain.indexOf("fetchAniSkipLeg(")
        val animeSkipAt = chain.indexOf("fetchAnimeSkipLeg(")

        assertTrue(
            "IntroDB.app, TheIntroDB, SkipDB, AniSkip, then Anime Skip last",
            introDbAppAt in 0 until theIntroDbAt &&
                theIntroDbAt in 0 until skipDbAt &&
                skipDbAt in 0 until aniSkipAt &&
                aniSkipAt in 0 until animeSkipAt
        )
        assertTrue(
            "Anime Skip is only asked while a core kind is still open, so a fully " +
                "answered title never spends a rate-limited lookup",
            chain.substringAfter("fetchAniSkipLeg(")
                .substringBefore("fetchAnimeSkipLeg(")
                .contains("if (introDbChainStillOpen(merged)) {")
        )
        assertEquals(
            "each answered leg checks whether anything is still missing before " +
                "going on - the early exit, once per source",
            3,
            chain.windowed("if (!introDbChainStillOpen(merged)) return@withContext result()".length)
                .count { it == "if (!introDbChainStillOpen(merged)) return@withContext result()" }
        )
        assertTrue(
            "and a leg that answers is merged, never returned outright - a first " +
                "source with only an intro no longer ends the lookup",
            chain.contains("merged = mergeIntroDbStamps(") &&
                !chain.contains("if (markers.isNotEmpty()) return@withContext markers")
        )
    }

    @Test
    fun `every request keeps the chain's User-Agent and shares its client`() {
        val request = helpers.substringAfter("internal fun introDbRequest(")
            .substringBefore("internal fun fetchIntroDbJson(")
        assertTrue(
            "one builder, so no source can forget the header",
            request.contains(""".header("User-Agent", INTRO_DB_USER_AGENT)""")
        )
        assertTrue(
            "and one client, with the 5s per-request ceiling that bounds a slow source",
            helpers.contains("internal val introDbHttpClient") &&
                helpers.contains("callTimeout(5, TimeUnit.SECONDS)")
        )
        // Everything goes through the same two: no new OkHttp stack, no retry.
        // The two new reader legs go through the same fetch, and the anime leg
        // goes through the hub - which has its own clients and its own
        // User-Agent, both asserted in the hub's contract test.
        val newCalls = listOf(
            "fetchSkipDbStamps",
            "fetchAniSkipStamps"
        ).all { name ->
            helpers.substringAfter("internal suspend fun $name(").contains("fetchIntroDbJson(")
        }
        assertTrue("each new leg reads through fetchIntroDbJson", newCalls)
        assertFalse("no retry/backoff was added", helpers.contains("retryOnConnectionFailure(true)"))
    }

    @Test
    fun `reading is the whole surface - no submissions, no keys`() {
        val all = helpers + chainRules
        listOf(
            "\"submit\"",
            "api_key",
            "apiKey",
            "Authorization",
            "/submissions",
            "POST"
        ).forEach { forbidden ->
            assertFalse("the chain must stay read-only: $forbidden", all.contains(forbidden))
        }
    }

    // ── F2: button-only ──────────────────────────────────────────────────

    @Test
    fun `an AniSkip stamp never auto-skips, whatever the toggles say`() {
        val rule = autoSkip.substringAfter("fun shouldAutoSkip(")
            .substringBefore("fun isSkippableSegment(")
        assertTrue(
            "the source check runs before the kind check, so no toggle can reach it",
            rule.indexOf("stamp.source.buttonOnly") in 0 until
                rule.indexOf("autoSkipsType(stamp.type, settings)")
        )
        // The decision names no source any more: which sources are guesses is a
        // property of the SOURCE, so the third one (chapter titles) is covered
        // by the same line and cannot be forgotten here.
        assertTrue(
            "and button-only is the source's own answer, not a list in the rule",
            model.contains("val buttonOnly: Boolean") &&
                model.contains(
                    "get() = this == AniSkip || this == AnimeSkip || this == ChapterTitles"
                )
        )
        assertTrue(
            "the source marker is what makes it checkable after the merge",
            model.contains("val source: IntroDbSource = IntroDbSource.IntroDbApp")
        )
        assertTrue(
            "the button path is untouched: it offers a row on shape alone",
            autoSkip.contains(
                "fun isSkippableSegment(stamp: IntroDbStamp, durationMs: Long): Boolean {"
            ) &&
                autoSkip.substringAfter("fun isSkippableSegment(")
                    .substringBefore("fun targetMs(")
                    .let { body -> !body.contains("AniSkip") && !body.contains("confidence") }
        )
    }

    // ── F3: duration and title reach the chain ───────────────────────────

    @Test
    fun `all three engines pass the duration and the show title`() {
        listOf(
            EXTERNAL,
            MPV,
            NATIVE
        ).forEach { path ->
            val activity = source(path)
            val call = callText(activity, "IntroDbLookup.load(")
            val lookupContext = activity.substringAfter("IntroDbIdentityResolver.resolve(")
                .substringBefore("IntroDbLookup.load(")
            assertTrue(
                "$path must resolve the identity bundle locally",
                activity.contains("IntroDbIdentityResolver.resolve(") &&
                    lookupContext.contains("durationMs")
            )
            assertTrue(
                "$path must pass the title/duration to the lookup",
                call.contains("showTitle") || call.contains("itemName") ||
                    activity.contains("itemName.takeIf")
            )
        }
        assertTrue(
            "the signature keeps its old shape for anything else, with the new values defaulted",
            helpers.contains(
                "internal suspend fun fetchIntroDbStamps(\n" +
                    "    parentId: String,\n" +
                    "    season: Int?,\n" +
                    "    episode: Int?,\n" +
                    "    durationMs: Long? = null,\n" +
                    "    showTitle: String? = null,\n" +
                    "    animeSkipClientId: String? = null\n" +
                    "): List<IntroDbStamp>"
            )
        )
    }

    // ── The panel's marker filter (spec 2026-11-29) ──────────────────────

    /**
     * The end panel and the skip button need different things from a credits
     * row - a START versus a sane LENGTH - so they must never share a guard
     * again. They did until this spec: the panel filtered with
     * `isSkippableSegment`, whose 10-minute ceiling refuses a normal movie's
     * credits roll, and the panel silently fell back to the 98% point.
     */
    @Test
    fun `the end panel reads a credits start, the skip button reads a length`() {
        val nativePanel = source(NATIVE)
            .substringAfter("private fun maybeTriggerEndPanels(")
            .substringBefore("private fun endPanelPercentTriggerMs(")
        val mpvPanel = source(MPV)
            .substringAfter("private fun endPanelTriggerMs(")
            .substringBefore("private fun showEndPanels(")

        assertTrue(
            "the main player's panel filter uses the panel's own eligibility, with its own duration",
            nativePanel.contains("AutoSkipRules.isPanelCreditsMarker(it, dur)")
        )
        assertTrue(
            "and MPV uses the same function, so the two engines cannot disagree",
            mpvPanel.contains("AutoSkipRules.isPanelCreditsMarker(it, durationMs)")
        )
        assertFalse(
            "the main player's panel must not reuse the skip button's length guard",
            nativePanel.contains("isSkippableSegment")
        )
        assertFalse(
            "nor may MPV's",
            mpvPanel.contains("isSkippableSegment")
        )
        listOf(NATIVE, MPV).forEach { path ->
            val activity = source(path)
            val panel = if (path == NATIVE) nativePanel else mpvPanel
            assertTrue(
                "$path's skip button still routes through the shared offer guard",
                activity.replace(panel, "").contains("AutoSkipRules.activeSegment(")
            )
        }
    }

    @Test
    fun `the panel's eligibility consults neither the length ceiling nor an end`() {
        val rule = autoSkip.substringAfter("fun isPanelCreditsMarker(")
            .substringBefore("\n    }\n")

        assertFalse(
            "the 10-minute ceiling is the skip guard's alone",
            rule.contains("MAX_SEGMENT_MS")
        )
        assertFalse(
            "and the end is never resolved for the panel: only the start is read",
            rule.contains("segmentEndMs(")
        )
        assertTrue(
            "credits and outros only",
            rule.contains("IntroDbMarkerType.Credits") && rule.contains("IntroDbMarkerType.Outro")
        )
        assertTrue(
            "while the skip guard keeps its ceiling, type-aware for F2 credits",
            autoSkip.contains(
                "fun isSkippableSegment(stamp: IntroDbStamp, durationMs: Long): Boolean {" +
                    "\n        val end = segmentEndMs(stamp, durationMs) ?: return false" +
                    "\n        val cap = if (stamp.type == IntroDbMarkerType.Credits) {" +
                    "\n            MAX_CREDITS_SEGMENT_MS" +
                    "\n        } else {" +
                    "\n            MAX_SEGMENT_MS" +
                    "\n        }" +
                    "\n        return end > stamp.startMs && end - stamp.startMs <= cap"
            )
        )
    }

    // ── Anime Skip: the fifth leg (spec 2026-11-13) ──────────────────────

    @Test
    fun `Anime Skip is asked with the client id header, and nothing else`() {
        val request = helpers.substringAfter("internal fun animeSkipRequest(")
            .substringBefore("internal fun fetchAnimeSkipJson(")

        assertTrue(
            "the one documented endpoint, as a body-carrying request",
            request.contains(".url(ANIME_SKIP_GRAPHQL_URL)") &&
                request.contains(".post(")
        )
        assertTrue(
            "the client id travels as X-Client-ID",
            request.contains(""".header(ANIME_SKIP_CLIENT_ID_HEADER, clientId)""") &&
                helpers.contains("""internal const val ANIME_SKIP_CLIENT_ID_HEADER = "X-Client-ID"""")
        )
        assertTrue(
            "and the chain's User-Agent goes with it",
            request.contains(""".header("User-Agent", INTRO_DB_USER_AGENT)""")
        )
        assertFalse(
            "no Bearer token: the authenticated flow is mutation-only and unused",
            request.contains("Bearer")
        )
        assertFalse(
            "the id is never a query parameter, so no URL log can capture it",
            request.contains("client_id=")
        )
    }

    @Test
    fun `a blank client id ends the leg before any request`() {
        val fetcher = helpers.substringAfter("internal suspend fun fetchAnimeSkipStamps(")
            .substringBefore("internal fun readAnimeSkipShowByAniListId(")

        assertTrue(
            "episode-addressed, so a movie never reaches it",
            fetcher.contains("val episodeNumber = episode ?: return emptyList()")
        )
        assertTrue(
            "and the credential gate runs before the first lookup",
            fetcher.indexOf("if (client.isEmpty()) return emptyList()") in 0 until
                fetcher.indexOf("fetchAnimeSkipJson(")
        )
        assertTrue(
            "every failure - no show, no episode, no timestamps, an error envelope - " +
                "is no data rather than a throw",
            fetcher.contains("?: return emptyList()") &&
                helpers.contains("errors != null && errors.length() > 0")
        )
        assertTrue(
            "a 429 parks the leg instead of retrying inside the window",
            helpers.contains("response.code == 429") &&
                helpers.contains("animeSkipParkedUntilMs = System.currentTimeMillis() + ANIME_SKIP_RATE_LIMIT_PARK_MS") &&
                helpers.contains("if (System.currentTimeMillis() < animeSkipParkedUntilMs) return null")
        )
        assertTrue(
            "and it is still bounded by the chain's own 5s client, not a longer timeout",
            helpers.substringAfter("internal fun fetchAnimeSkipJson(")
                .contains("introDbHttpClient.newCall(")
        )
    }

    @Test
    fun `the show is resolved by AniList id through the real external-id query`() {
        // The spec asked for a MAL-id lookup if the live schema had one, and for
        // a reported answer. The schema has findShowsByExternalId, whose only
        // service is ANILIST - so the hub's AniList id is the authoritative path,
        // and a title search is only the fallback.
        assertTrue(
            "the verified query, with the exact-link filter the loose match needs",
            chainRules.contains("findShowsByExternalId(service: ANILIST, serviceId: ") &&
                helpers.substringAfter("internal fun readAnimeSkipShowByAniListId(")
                    .substringBefore("internal fun readAnimeSkipShowByTitle(")
                    .contains("""link.optString("serviceId").trim() == wanted""")
        )
        assertTrue(
            "the id comes from the hub - the same cached resolution AniSkip uses",
            helpers.contains("AnimeIdHub.resolve(") &&
                helpers.contains(".anilistId")
        )
        assertTrue(
            "and the title gate is the chain's own, for the fallback path only",
            helpers.substringAfter("internal fun readAnimeSkipShowByTitle(")
                .substringBefore("internal fun readAnimeSkipEpisodes(")
                .contains("animeTitleMatches(")
        )
    }

    @Test
    fun `Anime Skip timestamps are points, and the pairing keeps every bound`() {
        val reader = helpers.substringAfter("internal fun readAnimeSkipTimestamps(")
            .substringBefore("/** A JSON string field")

        assertTrue(
            "`at` is read as the float in seconds the API sends",
            reader.contains("AnimeSkipPoint(atSeconds = at, typeName = timestamp.optJSONObject(\"type\")?.optString(\"name\"))")
        )
        assertTrue(
            "and the point model documents why: no interval exists to read",
            chainRules.contains("internal data class AnimeSkipPoint(val atSeconds: Double, val typeName: String?)")
        )
        assertTrue(
            "every stamp is marked as Anime Skip's, with no invented confidence",
            chainRules.substringAfter("internal fun pairAnimeSkipTimestamps(")
                .contains("source = IntroDbSource.AnimeSkip") &&
                chainRules.substringAfter("internal fun pairAnimeSkipTimestamps(")
                    .contains("confidence = null")
        )
    }

    @Test
    fun `the client id is a synced credential and is never hardcoded`() {
        val prefs = source(PREFERENCES)

        assertTrue(
            "it lives in the encrypted, profile-scoped store the other keys use",
            prefs.contains("getString(KEY_ANIME_SKIP_CLIENT_ID, \"\")") &&
                prefs.contains("apiKeyPrefs(context).edit().putString(KEY_ANIME_SKIP_CLIENT_ID")
        )
        assertTrue(
            "and travels in the account's api_keys blob, like the MDBList key",
            prefs.substringAfter("val SYNCED_API_KEYS").substringBefore(")")
                .contains("KEY_ANIME_SKIP_CLIENT_ID")
        )
        assertTrue(
            "a save stamps the edit so the merge can order it",
            prefs.contains("stampApiKeyEdit(context, KEY_ANIME_SKIP_CLIENT_ID")
        )
        assertFalse(
            "the npm README's shared example id is never shipped",
            (helpers + chainRules + prefs).contains("ZGfO0sMF3eCwLYf8yMSCJjlynwNGRXWE")
        )
        assertFalse(
            "and the leg logs nothing that could carry it",
            helpers.substringAfter("internal fun animeSkipRequest(")
                .substringBefore("internal fun fetchAnimeSkipJson(")
                .contains("Log.")
        )
    }

    // ── helpers ──────────────────────────────────────────────────────────

    /** The argument list of the first [callee] call, nested calls intact. */
    private fun callText(src: String, callee: String): String {
        val from = src.indexOf(callee)
        if (from < 0) return ""
        var index = from + callee.length
        var depth = 1
        while (index < src.length && depth > 0) {
            when (src[index]) {
                '(', '{', '[' -> depth++
                ')', '}', ']' -> depth--
            }
            index++
        }
        return src.substring(from + callee.length, index - 1)
    }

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
        const val ROOT = "com/kennyb1201/kbstream/ui/player/"
        const val HELPERS = "${ROOT}IntroDbHelpers.kt"
        const val MODEL = "${ROOT}IntroDbModel.kt"
        const val CHAIN_RULES = "${ROOT}IntroDbChainRules.kt"
        const val AUTO_SKIP = "${ROOT}AutoSkipRules.kt"
        const val HUB = "com/kennyb1201/kbstream/data/anime/AnimeIdHub.kt"
        const val PREFERENCES = "com/kennyb1201/kbstream/data/settings/AppPreferences.kt"
        const val EXTERNAL = "${ROOT}ExternalPlayerActivity.kt"
        const val MPV = "${ROOT}MpvPlayerActivity.kt"
        const val NATIVE = "${ROOT}NativePlayerActivity.kt"
    }
}
