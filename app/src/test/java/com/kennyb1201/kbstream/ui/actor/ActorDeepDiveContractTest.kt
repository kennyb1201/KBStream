package com.kennyb1201.kbstream.ui.actor

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The actor-screen deep dive's fixes, pinned where a JVM cannot compose them.
 *
 * The pure rules are unit-tested directly ([ActorFilmographyRulesTest]); what
 * this pins is the WIRING the dive could only see in source: the crew section on
 * both screens, the error and empty branches, the silent-press fallbacks, the
 * sibling-profile filter on the badge sets, and the null-person state.
 *
 * Read from the source: these are Compose branches, a ViewModel that wants an
 * Application, and two profiles, none of which stand up on a JVM.
 */
class ActorDeepDiveContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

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
        return file.readText().replace(Regex("\\s+"), " ")
    }

    private fun viewModel(): String = source(VIEW_MODEL)
    private fun tv(): String = source(TV_SCREEN)
    private fun mobile(): String = source(MOBILE_SCREEN)

    private fun occurrences(haystack: String, needle: String): Int {
        var count = 0
        var from = 0
        while (true) {
            val at = haystack.indexOf(needle, from)
            if (at < 0) return count
            count++
            from = at + needle.length
        }
    }

    // ── C1: the crew section ─────────────────────────────────────────────

    @Test
    fun `the actor page has a crew section on both screens`() {
        val vm = viewModel()
        assertTrue(
            "the cast-only sort is the page that hid the work a director or " +
                "writer was tapped for; the crew rule must exist",
            vm.contains("fun sortedCrewCredits(person: TmdbPersonDetail?): List<TmdbPersonCredit>") &&
                vm.contains("internal fun sortedCrewFilmography(")
        )
        val tvSource = tv()
        assertTrue(
            "the TV page must paint a crew rail",
            tvSource.contains("stringResource(R.string.actor_directing_writing)") &&
                tvSource.contains("item(key = ACTOR_CREW_RAIL)") &&
                tvSource.contains("viewModel.sortedCrewCredits(p)")
        )
        val mobileSource = mobile()
        assertTrue(
            "and so must the phone page",
            mobileSource.contains("stringResource(R.string.actor_directing_writing)") &&
                mobileSource.contains("viewModel.sortedCrewCredits(person)")
        )
    }

    // ── C2: the zero-credits error consults cast AND crew ────────────────

    @Test
    fun `filtered-empty is the empty state, not a load error`() {
        assertFalse(
            "a person whose credits were all filtered must not carry a load error",
            viewModel().contains("TMDB returned this person but with zero credits")
        )
        assertTrue(
            "the empty state still paints on both surfaces",
            tv().contains("stringResource(R.string.actor_no_credits)") &&
                mobile().contains("stringResource(R.string.actor_no_credits)")
        )
    }

    @Test
    fun `the TV error branch is gated on there being no person, as on the phone`() {
        assertTrue(
            "a loaded person's header must not be replaced by the zero-credits " +
                "message - the same gate the phone page already applied",
            tv().contains("error != null && loadedPerson == null ->")
        )
        assertTrue(
            "and the phone keeps its own gate",
            mobile().contains("error != null && person == null ->")
        )
    }

    // ── C3: a press never dies silently on a missing IMDb id ─────────────

    @Test
    fun `a card press falls back to the TMDB id when IMDb resolution fails`() {
        val vm = viewModel()
        assertTrue(
            "the Detail route resolves a TMDB id itself, so the press must navigate " +
                "by it rather than dropping the click",
            vm.contains(
                "val routeId = imdbId?.takeIf { it.isNotBlank() } ?: " +
                    "WatchedStatusKeys.tmdbKeyId(tmdbId)"
            ) && vm.contains("onNavigateDetail(normalizedType, routeId)")
        )
    }

    @Test
    fun `the watched menu rows fall back to the TMDB flavor too`() {
        val vm = viewModel()
        assertTrue(
            "Mark as Watched must not be a silent no-op when there is no IMDb id",
            vm.contains("markWatchedLocal( WatchedStatusKeys.tmdbKeyId(tmdbId), normalizedType )")
        )
        assertTrue(
            "nor Mark as Unwatched",
            vm.contains("markUnwatchedLocal( WatchedStatusKeys.tmdbKeyId(tmdbId), normalizedType )")
        )
    }

    // ── C6: both badge sets carry this profile's own state (spec 2026-12-01) ──

    @Test
    fun `both badge sets publish without a sibling-ownership filter`() {
        val vm = viewModel()

        // SUPERSEDED: C6 pinned the filter that dropped a credit whose title
        // another profile owned. Every tracker leg behind the watched cache
        // resolves per ACTIVE profile, so the filter had nothing foreign left
        // to withhold - it only stripped this profile's own signed-in badges.
        // The gate and its explicit-mark exemption are gone from both sets.
        listOf(
            "siblingOwnedMarkerIdsFor",
            "keyOwnedByAnotherProfile",
            "explicitWatchedKeys",
            "explicitWatchedOverrideKeys",
            "titleOwnedByAnotherProfile"
        ).forEach { term ->
            assertEquals(
                "the actor page must not carry $term any more",
                0,
                occurrences(vm, term)
            )
        }
        assertTrue(
            "both sets still ask the cache through the shared key math",
            vm.contains("matches = watchedStatusRepository::isWatchedCached") &&
                vm.contains("matches = watchedStatusRepository::isPartiallyWatchedCached")
        )
        assertTrue(
            "and the eye set still subtracts the completed one, as a Set",
            vm.contains(".toSet() - watchedKeys.value")
        )
    }

    // ── C7: a null person names the state on both screens ────────────────

    @Test
    fun `a person that loaded nothing says so, with a retry, on both screens`() {
        val tvSource = tv()
        assertTrue(
            "the TV `when` used to fall off the end into a blank screen",
            tvSource.contains("message = stringResource(R.string.actor_load_failed)") &&
                tvSource.contains("onRetry = { viewModel.load(actorId) }")
        )
        val mobileSource = mobile()
        assertTrue(
            "the phone used to leave a name-less header and nothing else",
            mobileSource.contains("message = stringResource(R.string.actor_load_failed)") &&
                mobileSource.contains("onAction = { viewModel.load(actorId) }")
        )
    }

    // ── I1: the empty state, on TV too ───────────────────────────────────

    @Test
    fun `the TV page names the empty filmography the phone already named`() {
        assertTrue(
            "a loaded person with every credit hidden drew the bio and nothing else",
            tv().contains("stringResource(R.string.actor_no_credits)") &&
                tv().contains("if (movies.isEmpty() && tvShows.isEmpty() && crewCredits.isEmpty()) {")
        )
        assertTrue(
            "and the phone's empty state covers the crew section too",
            mobile().contains("if (movies.isEmpty() && tvShows.isEmpty() && crewCredits.isEmpty()) {")
        )
    }

    // ── D-1/D-2: top work falls back to crew, both sites select it ───────

    @Test
    fun `both top-work consumers select through the one function`() {
        val vm = viewModel()

        assertTrue(
            "the header's slot and its backdrop must come from the SAME selection: " +
                "the bug was the two sites disagreeing by construction, so a fix to " +
                "one was overwritten by the other (spec 2026-11-30, D-1)",
            vm.contains("_topWorkCredit.value = result?.let { topWorkCreditFor(it) }") &&
                vm.contains("val topCredit = topWorkCreditFor(person)")
        )
        assertTrue(
            "and neither site may go back to the cast list directly",
            !vm.contains("sortedCredits(it).firstOrNull()") &&
                !vm.contains("sortedCrewCredits(it).firstOrNull()")
        )
    }

    @Test
    fun `the top-work selection falls back to the crew filmography`() {
        val vm = viewModel()
        assertTrue(
            "a pure director/writer's page used to show no 'Known for' line and no " +
                "backdrop while the DIRECTING & WRITING rail below proved the work; " +
                "Batch H1 also makes crew win over a demoted talk/self cast lead",
            vm.contains(
                "internal fun topWorkCreditFor(person: TmdbPersonDetail?): " +
                    "TmdbPersonCredit? = actorTopWorkWinner("
            ) &&
                vm.contains("sortedCastFilmography(person?.combinedCredits?.cast.orEmpty()).firstOrNull()") &&
                vm.contains("sortedCrewFilmography(person?.combinedCredits?.crew.orEmpty()).firstOrNull()") &&
                vm.contains("internal fun actorTopWorkWinner(")
        )
    }

    @Test
    fun `both surfaces word the known-for line through the one rule`() {
        assertTrue(
            "the TV header names the job through the shared line",
            tv().contains("text = actorKnownForLine(credit)")
        )
        assertTrue(
            "and the phone passes the shared title from the filtered top work, so the two cannot drift",
            mobile().contains(
                "knownFor = visibleTopWorkCredit?.let { actorKnownForTitle(it) }"
            )
        )
        assertTrue(
            "with the job suffix written once",
            viewModel().contains("return \"\$title \\u2014 \$job\"")
        )
    }

    @Test
    fun `actor batch c wires bounded progressive kids, only-show and filtered header`() {
        val vm = viewModel()
        assertTrue(
            "same-identity rapid loads coalesce onto the in-flight fetch",
            vm.contains(
                "if (loadJob?.isActive == true && loadInFlight && _error.value == null &&"
            )
        )
        assertTrue(
            "the Actor page uses the progressive kids certification read",
            vm.contains("tmdbRepository.getPersonForActor(personId, onProgress)")
        )
        assertTrue(
            "the filtered header loads its own backdrop",
            vm.contains("fun requestHeaderBackdrop(credit: TmdbPersonCredit?)")
        )
        assertTrue(
            "both surfaces gate the filmography through the only-show language rule",
            tv().contains("actorCreditAllowedByOnlyShowLanguage") &&
                mobile().contains("actorCreditAllowedByOnlyShowLanguage")
        )
        assertTrue(
            "the TV skeleton yields to the first progressive certified person",
            tv().contains("isLoading && loadedPerson == null -> KBSkeletonRailStack(")
        )
        val repo = source("com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt")
        assertTrue(
            "person certification is deduped, bounded and time-limited",
            repo.contains("val keys = credits.mapNotNull { personCreditCeilingKey(it) }.distinct()") &&
                repo.contains("personCertSemaphore.withPermit") &&
                repo.contains("withTimeoutOrNull(PERSON_CREDIT_CERT_TIMEOUT_MS)")
        )
        assertTrue(
            "cast and crew certify together through the progressive reader",
            repo.contains("internal suspend fun getPersonForActor(") &&
                repo.contains("personInFlight.putIfAbsent(cacheKey, deferred)")
        )
    }

    private companion object {
        const val VIEW_MODEL = "com/kennyb1201/kbstream/ui/actor/ActorViewModel.kt"
        const val TV_SCREEN = "com/kennyb1201/kbstream/ui/actor/ActorScreen.kt"
        const val MOBILE_SCREEN = "com/kennyb1201/kbstream/ui/mobile/ActorScreenMobile.kt"
    }
}
