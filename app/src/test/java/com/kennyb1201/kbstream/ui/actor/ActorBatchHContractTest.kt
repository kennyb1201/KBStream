package com.kennyb1201.kbstream.ui.actor

import com.kennyb1201.kbstream.data.player.MoreFromTitleIdentity
import com.kennyb1201.kbstream.data.player.PlayerPanelCrew
import com.kennyb1201.kbstream.data.player.PlayerPanelKnownForCandidate
import com.kennyb1201.kbstream.data.player.PlayerPanelPersonCard
import com.kennyb1201.kbstream.data.player.PlayerPanelPersonScope
import com.kennyb1201.kbstream.data.player.PlayerPanelPersonStore
import com.kennyb1201.kbstream.data.player.knownForExcluding
import com.kennyb1201.kbstream.data.player.selectMoreFromCrew
import com.kennyb1201.kbstream.data.tmdb.TmdbCombinedCredits
import com.kennyb1201.kbstream.data.tmdb.TmdbPersonCredit
import com.kennyb1201.kbstream.data.tmdb.TmdbPersonDetail
import com.kennyb1201.kbstream.data.tmdb.canonicalPersonCreditMediaType
import com.kennyb1201.kbstream.data.tmdb.sanitizePersonPayload
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Actor Batch H: ranking and consumer parity (H1-H5).
 *
 * The pure ranking/boundary/known-for rules are asserted directly; the
 * remaining surface wiring is pinned by source contracts, matching the Actor
 * batch contract tests that came before it.
 */
class ActorBatchHContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

    private fun read(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun flat(path: String): String = read(path).replace(Regex("\\s+"), " ")

    private val tvActorPath = "com/kennyb1201/kbstream/ui/actor/ActorViewModel.kt"
    private val tmdbModelsPath = "com/kennyb1201/kbstream/data/tmdb/TmdbModels.kt"
    private val tmdbRepoPath = "com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt"
    private val blendPath = "com/kennyb1201/kbstream/data/tmdb/RecommendationBlend.kt"
    private val kbLoaderPath = "com/kennyb1201/kbstream/data/kb/KBContentLoader.kt"
    private val panelLoaderPath =
        "com/kennyb1201/kbstream/data/player/PlayerPanelPersonLoader.kt"
    private val panelMoreFromPath =
        "com/kennyb1201/kbstream/data/player/PlayerPanelMoreFrom.kt"

    // ── H1: talk/self demotion (Decision 4) ──────────────────────────────

    @Test
    fun `talk and self appearances rank below film work and never take known-for over directing`() {
        val talk = TmdbPersonCredit(
            id = 10,
            name = "The Tonight Show",
            mediaType = "tv",
            character = "Self",
            popularity = 999.0,
            voteAverage = 8.5,
            voteCount = 99_999,
            genreIds = listOf(10767)
        )
        val film = TmdbPersonCredit(
            id = 1,
            title = "Arrival",
            mediaType = "movie",
            character = "Louise Banks",
            popularity = 10.0,
            voteAverage = 7.5,
            voteCount = 500,
            posterPath = "/arrival.jpg"
        )
        val director = TmdbPersonCredit(
            id = 2,
            title = "Dune",
            mediaType = "movie",
            department = "Directing",
            job = "Director",
            popularity = 20.0,
            voteAverage = 8.0,
            voteCount = 1000,
            posterPath = "/dune.jpg"
        )

        val castRail = sortedCastFilmography(listOf(talk, film))
        assertEquals("a demoted credit still paints in the rail", setOf(1, 10), castRail.map { it.id }.toSet())
        assertEquals("film work ranks above the talk/self appearance", 1, castRail.first().id)
        assertEquals(
            "demotion is not deletion",
            listOf(1, 10),
            castRail.map { it.id }
        )

        val person = TmdbPersonDetail(
            id = 7,
            name = "Person",
            combinedCredits = TmdbCombinedCredits(cast = listOf(talk), crew = listOf(director))
        )
        assertEquals(
            "a talk/self cast lead never takes Known-for over a directing career",
            2,
            topWorkCreditFor(person)?.id
        )
        assertEquals(
            "Known for Dune \u2014 Director",
            actorKnownForLine(topWorkCreditFor(person)!!)
        )
        assertEquals(
            "the filtered header selection uses the same rule",
            2,
            actorVisibleTopWorkCredit(listOf(talk), listOf(director))?.id
        )
    }

    @Test
    fun `BYW and Actor consume one shared talk-self definition`() {
        val actor = read(tvActorPath)
        val blend = read(blendPath)
        assertFalse("the old second keyword list is gone", actor.contains("TALK_VARIETY_KEYWORDS"))
        assertTrue(
            "Actor consumes the shared BYW definition",
            actor.contains("isTalkOrSelfCredit(genreIds, character)")
        )
        assertTrue(
            "BYW owns the one definition",
            blend.contains("internal fun isTalkOrSelfCredit(") &&
                blend.contains("!keepRecommendedGenre(genreIds, parentIsUnscripted) || isSelfAppearance(character)")
        )
        assertTrue(
            "BYW's person tier reads that same function",
            blend.contains("!isTalkOrSelfCredit(credit.genreIds, credit.character, parentIsUnscripted)")
        )
    }

    // ── H2: role winner by episode count ─────────────────────────────────

    @Test
    fun `multi-role series captions the highest-episode role and single role is unchanged`() {
        val cameo = TmdbPersonCredit(
            id = 119,
            name = "Blackadder",
            mediaType = "tv",
            character = "Aaron Cameo",
            episodeCount = 1
        )
        val main = TmdbPersonCredit(
            id = 119,
            name = "Blackadder",
            mediaType = "tv",
            character = "Zed Main",
            episodeCount = 22
        )

        val collapsed = sortedCastFilmography(listOf(cameo, main))
        assertEquals("one card per title", 1, collapsed.size)
        assertEquals(
            "episode count beats alphabetical order for the main role",
            "Zed Main",
            collapsed.single().character
        )
        assertEquals(
            "the shared filmography ranking makes the same role choice",
            "Zed Main",
            listOf(cameo, main).sortedWith(filmographyRanking()).first().character
        )

        val single = TmdbPersonCredit(
            id = 120,
            name = "Single Role Show",
            mediaType = "tv",
            character = "Only Role",
            episodeCount = 3
        )
        assertEquals(
            "a single-role series is byte-identical",
            "Only Role",
            sortedCastFilmography(listOf(single)).single().character
        )
        assertTrue(
            "episode_count is parsed from the existing payload",
            read(tmdbModelsPath).contains(
                "@Json(name = \"episode_count\") val episodeCount: Int? = null"
            )
        )
    }

    // ── H3: ranked header backdrop art ───────────────────────────────────

    @Test
    fun `actor header backdrop uses the shared ranked hero resolver`() {
        val vm = flat(tvActorPath)
        assertTrue(
            "the shared hero artwork resolver is injected",
            vm.contains("private val heroArtworkRepository: TmdbHeroArtworkRepository")
        )
        assertTrue(
            "both header backdrop paths use the ranked resolver",
            vm.contains("private suspend fun rankedBackdropUrl(credit: TmdbPersonCredit): String?") &&
                vm.contains("heroArtworkRepository.resolve(") &&
                vm.contains("val rankedUrl = rankedBackdropUrl(topCredit)") &&
                vm.contains("val url = rankedBackdropUrl(credit)")
        )
        assertTrue(
            "the old direct payload-path paint is gone",
            !vm.contains("_topWorkBackdropUrl.value = topCredit.backdropPath") &&
                !vm.contains("_headerBackdropUrl.value = credit.backdropPath")
        )
    }

    // ── H4: identity checks at the boundary ──────────────────────────────

    @Test
    fun `malformed person payload is sanitized and mismatched identity is rejected`() {
        val payload = TmdbPersonDetail(
            id = 55,
            name = "Person",
            combinedCredits = TmdbCombinedCredits(
                cast = listOf(
                    TmdbPersonCredit(id = 1, title = "Film", mediaType = "MOVIE"),
                    TmdbPersonCredit(id = 2, name = "Show", mediaType = "Tv"),
                    TmdbPersonCredit(id = 3, title = "Unknown", mediaType = "podcast"),
                    TmdbPersonCredit(id = 0, title = "No id", mediaType = "movie")
                ),
                crew = listOf(
                    TmdbPersonCredit(id = 4, title = "Crew", mediaType = " series ")
                )
            )
        )

        val cleaned = sanitizePersonPayload(55, payload)
        assertEquals(55, cleaned.person?.id)
        assertFalse(cleaned.idMismatch)
        assertEquals("unknown-type and non-positive-id credits are counted", 2, cleaned.excludedCredits)
        assertEquals(
            listOf("movie", "tv"),
            cleaned.person?.combinedCredits?.cast?.map { it.mediaType }
        )
        assertEquals(
            listOf("tv"),
            cleaned.person?.combinedCredits?.crew?.map { it.mediaType }
        )
        assertEquals("the raw payload is never mutated", "podcast", payload.combinedCredits?.cast?.get(2)?.mediaType)

        val mismatch = sanitizePersonPayload(55, payload.copy(id = 99))
        assertNull("a mismatched result id can never paint under the wrong person", mismatch.person)
        assertTrue(mismatch.idMismatch)

        val eligible = listOf(
            TmdbPersonCredit(id = 9, title = "Upper", mediaType = "TV"),
            TmdbPersonCredit(id = 10, title = "Unknown", mediaType = "podcast")
        ).eligibleCredits()
        assertEquals(listOf("tv"), eligible.map { it.mediaType })
        assertEquals("movie", canonicalPersonCreditMediaType("Movie"))
        assertEquals("tv", canonicalPersonCreditMediaType("SERIES"))
        assertNull(canonicalPersonCreditMediaType("podcast"))
    }

    @Test
    fun `repository logs named boundary diagnostics at parse`() {
        val repo = flat(tmdbRepoPath)
        assertTrue(repo.contains("val boundary = sanitizePersonPayload(personId, fetched)"))
        assertTrue(repo.contains("ACTOR_PERSON_BOUNDARY"))
        assertTrue(repo.contains("idMismatch="))
        assertTrue(repo.contains("excludedCredits="))
    }

    // ── H5: consumer parity + panel poison remainder ─────────────────────

    @Test
    fun `panel person-card known-for excludes the current title in every slot`() {
        val candidates = listOf(
            PlayerPanelKnownForCandidate(1, "One"),
            PlayerPanelKnownForCandidate(2, "Two"),
            PlayerPanelKnownForCandidate(3, "Three"),
            PlayerPanelKnownForCandidate(4, "Four")
        )
        assertEquals(listOf("One", "Three", "Four"), knownForExcluding(candidates, 2, "Two"))
        assertEquals(listOf("One", "Two", "Four"), knownForExcluding(candidates, 3, "Three"))
        assertEquals(listOf("One", "Two", "Three"), knownForExcluding(candidates, 4, "Four"))
        assertEquals(listOf("One", "Two", "Three"), knownForExcluding(candidates, null, null))

        PlayerPanelPersonStore.clear()
        val scope = PlayerPanelPersonScope("profile-h", null, "en")
        val card = PlayerPanelPersonCard(
            personId = 5,
            name = "Person",
            knownFor = listOf("One", "Two", "Three")
        )
        PlayerPanelPersonStore.put(card, scope, candidates)
        assertEquals(
            "a cache hit for another title filters that title out of every slot",
            listOf("One", "Three", "Four"),
            PlayerPanelPersonStore.get(5, scope, 2, "Two")?.knownFor
        )
        assertEquals(
            "the same cached card on a third title excludes that title instead",
            listOf("One", "Two", "Four"),
            PlayerPanelPersonStore.get(5, scope, 3, "Three")?.knownFor
        )
        PlayerPanelPersonStore.clear()
        assertTrue(
            "the loader filters at read time, never once at cache-write time",
            read(panelLoaderPath).contains("knownForExcluding(") &&
                flat(panelLoaderPath).contains(
                    "PlayerPanelPersonStore.get(personId, scope, currentTitleId, currentTitleName)"
                )
        )
    }

    @Test
    fun `panel more-from shares the Actor ranking inputs and canonical identity`() {
        val director = PlayerPanelCrew(1, "Jane Doe", listOf("Director"))
        val talk = TmdbPersonCredit(
            id = 100,
            name = "Kimmel",
            mediaType = "tv",
            job = "Director",
            department = "Directing",
            posterPath = "/k.jpg",
            firstAirDate = "2010-01-01",
            popularity = 999.0,
            voteAverage = 7.0,
            voteCount = 1000,
            genreIds = listOf(10767)
        )
        val film = TmdbPersonCredit(
            id = 101,
            title = "Directed Film",
            mediaType = "movie",
            job = "Director",
            department = "Directing",
            posterPath = "/f.jpg",
            releaseDate = "2020-01-01",
            popularity = 10.0,
            voteAverage = 7.0,
            voteCount = 1000
        )
        val detail = TmdbPersonDetail(
            id = 1,
            name = "Jane Doe",
            combinedCredits = TmdbCombinedCredits(crew = listOf(talk, film))
        )
        val row = selectMoreFromCrew(
            listOf(director),
            mapOf(1 to detail),
            MoreFromTitleIdentity("movie", tmdbId = 999, titleName = "Current Movie")
        )
        assertEquals(
            "panel more-from uses the same H1 talk/self demotion as Actor",
            listOf(101, 100),
            row.map { it.id }
        )
    }

    @Test
    fun `KB rails and BYW person dedupe by canonical media type and id`() {
        val kb = flat(kbLoaderPath)
        assertTrue(
            "KB PERSON/DIRECTOR/WRITER rails collapse one card per title",
            kb.contains(".distinctBy { it.personCreditIdentityKey() }")
        )
        val blend = flat(blendPath)
        assertTrue(
            "BYW's person tier keys dedupe by mediaType+id",
            blend.contains("}.distinctBy { it.personCreditIdentityKey() }")
        )
        assertTrue(
            "panel more-from keys its title group the same way",
            flat(panelMoreFromPath).contains("val key = contribution.credit.personCreditIdentityKey()")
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
