package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.history.titleOwnedByAnotherProfile
import com.kennyb1201.kbstream.data.history.titleProfileKey
import com.kennyb1201.kbstream.data.history.titleProfileMediaType
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The ownership map's card rule, after the cards stopped obeying it.
 *
 * Reported, in the map's first life: "there's a kids show in my continue
 * watching on profile 1 that's supposed to be in profile 3". Local watch
 * history is profile-scoped, but the tracker accounts behind Continue Watching
 * used to be shared per ACCOUNT, so a show watched on one profile came back as
 * a card on every one of them. A local card only exists for a title the active
 * profile watched, so every local card claims its title for that profile, and a
 * tracker card whose title was owned elsewhere was dropped.
 *
 * SUPERSEDED (spec 2026-12-01). Every tracker leg now resolves per ACTIVE
 * profile (per-profile Simkl and Trakt tokens, a profile-scoped MDBList key, a
 * BingeCat mapping resolved from the active profile), and the fetch that
 * outlived a profile switch - the leak that actually bit - was fixed by
 * owner-stamping the CW snapshot. So the DROP half is gone; the RECORD half
 * stays, because the TorBox cloud-to-Library sync still reads the map and
 * starving it would un-gate a genuinely shared household account (§11).
 *
 * What is exercised here: the provenance predicate the kept rules still use,
 * the ownership predicate's multi-owner semantics (still consumed by the
 * TorBox sync), the key the two title vocabularies share, and the card's
 * subtitle rule. The Home drop-half's absence is pinned from the source at the
 * end, because the ViewModel needs a device and two profiles.
 */
class TrackerProfileOwnershipTest {

    private fun item(
        id: String,
        title: String = "Bluey",
        parentType: String? = "series"
    ) = UpNextItem(
        id = id,
        title = title,
        poster = null,
        badge = UpNextBadge.CONTINUE_WATCHING,
        parentType = parentType
    )

    // ── provenance ──────────────────────────────────────────────────────

    @Test
    fun `tracker ids are tracker sourced and local ones are not`() {
        assertTrue(isTrackerSourcedCard(item("simkl:22773")))
        assertTrue(isTrackerSourcedCard(item("mdblist:abc")))
        assertTrue(isTrackerSourcedCard(item("MDBList:abc")))

        // The anime legs (spec 2026-11-29, audit G13): their lists are
        // account-wide per username, the same shape as Simkl's and MDBList's.
        assertTrue(isTrackerSourcedCard(item("anilist:next:tmdb:97546")))
        assertTrue(isTrackerSourcedCard(item("kitsu:next:tmdb:97546")))
        // MAL's own CW leg (spec 2026-11-29, G4) is the same shape again, so
        // G13's follow-up gives it the same prefix (it used to be absent on a
        // premise - "MAL has no CW leg" - that this tree outgrew).
        assertTrue(isTrackerSourcedCard(item("mal:next:tmdb:97546")))

        assertFalse(isTrackerSourcedCard(item("history:tt123:2:5")))
        assertFalse(isTrackerSourcedCard(item("nextup:tt123")))
    }

    // ── the predicate the TorBox sync still consumes ────────────────────

    @Test
    fun `a title owned only by another profile answers true`() {
        // The predicate's surviving consumer is the TorBox cloud-to-Library
        // sync: one shared household account holds every profile's titles, and
        // mirroring all of it into the ambient profile is the content-mixing
        // bug. The wording is `titleOwnedByAnotherProfile`, not a card rule -
        // the card rule was deleted (spec 2026-12-01).
        assertTrue(
            titleOwnedByAnotherProfile(
                ownerByTitleKey = mapOf("title:series:bluey" to setOf("profile-3")),
                type = "series",
                title = "Bluey",
                activeProfileId = "profile-1"
            )
        )
    }

    @Test
    fun `a title the active profile also watched answers false`() {
        assertFalse(
            titleOwnedByAnotherProfile(
                ownerByTitleKey = mapOf("title:series:bluey" to setOf("profile-1")),
                type = "series",
                title = "Bluey",
                activeProfileId = "profile-1"
            )
        )
    }

    @Test
    fun `a title no profile on this device has watched is nobody's`() {
        // Cross-device Continue Watching: the tracker feed is the only reason
        // this title is known, and no local claim can be made about it.
        assertFalse(
            titleOwnedByAnotherProfile(
                ownerByTitleKey = emptyMap(),
                type = "series",
                title = "Bluey",
                activeProfileId = "profile-1"
            )
        )
    }

    @Test
    fun `no active profile answers false on every owner set`() {
        // Before the first profile is picked there is nothing to attribute to.
        assertFalse(
            titleOwnedByAnotherProfile(
                ownerByTitleKey = mapOf("title:series:bluey" to setOf("profile-3")),
                type = "series",
                title = "Bluey",
                activeProfileId = null
            )
        )
        assertFalse(
            titleOwnedByAnotherProfile(
                ownerByTitleKey = mapOf("title:series:bluey" to setOf("profile-3")),
                type = "series",
                title = "Bluey",
                activeProfileId = "  "
            )
        )
    }

    @Test
    fun `the ownership key is the rail's own card key`() {
        // Drift between these two would silently stop the TorBox sync's
        // predicate from ever matching, which is how the mirrored-library
        // regression would come back.
        val card = item("simkl:22773", title = "  Bluey  ", parentType = "tv")

        assertEquals(upNextTitleKey(card), titleProfileKey("tv", "  Bluey  "))
        assertEquals(upNextTitleKey(card), titleProfileKey("series", "Bluey"))
        assertEquals(upNextTitleKey(card), titleProfileKey("show", "bluey"))

        // And they cannot disagree about punctuation either: the normaliser is
        // shared, so "R.J." on one side and "RJ" on the other are one title.
        assertEquals(
            upNextTitleKey(item("simkl:1", title = "R.J. Decker", parentType = "series")),
            titleProfileKey("series", "RJ Decker")
        )
    }

    @Test
    fun `an unnamed title owns nothing`() {
        assertNull(titleProfileKey("series", null))
        assertNull(titleProfileKey("series", "   "))
    }

    @Test
    fun `media type collapses the way the rail collapses it`() {
        assertEquals("movie", titleProfileMediaType("Movie"))
        assertEquals("series", titleProfileMediaType("tv"))
        assertEquals("series", titleProfileMediaType("show"))
        assertEquals("unknown", titleProfileMediaType("anime"))
        assertEquals("unknown", titleProfileMediaType(null))
    }

    // ── multi-owner (spec C10/D4, §5.4) ─────────────────────────────────

    @Test
    fun `a title two profiles watched is not another profile's`() {
        // The household case: the same cartoon is watched on the kids profile
        // AND on profile 1. Single-owner made that a fight - whoever was
        // recorded last took the title away from the other. The predicate keeps
        // the set semantics for the sync that still reads it.
        val owners = mapOf("title:series:bluey" to setOf("profile-1", "kids"))

        assertFalse(
            "profile 1 watched it too, so it is not somebody else's",
            titleOwnedByAnotherProfile(owners, "series", "Bluey", "profile-1")
        )
        assertFalse(
            "and the kids profile owns its own viewing",
            titleOwnedByAnotherProfile(owners, "series", "Bluey", "kids")
        )
        assertTrue(
            "a profile that has never watched it still does not own it",
            titleOwnedByAnotherProfile(owners, "series", "Bluey", "profile-2")
        )
    }

    @Test
    fun `an empty owner set suppresses nothing`() {
        // What a purge leaves behind for a title nobody here owns any more.
        assertFalse(
            titleOwnedByAnotherProfile(
                ownerByTitleKey = mapOf("title:series:bluey" to emptySet()),
                type = "series",
                title = "Bluey",
                activeProfileId = "profile-1"
            )
        )
    }

    // ── the card sites: the drop half is gone (spec 2026-12-01) ─────────

    @Test
    fun `Home keeps a tracker card whatever the owner map says`() {
        val home = source(HOME_VM)
        assertFalse(
            "the card filter was deleted, so nothing can drop a tracker card for " +
                "a sibling's ownership",
            home.contains("trackerCardOwnedByAnotherProfile")
        )
        val rules = source(HOME_UP_NEXT)
        assertFalse(
            "and its rule is gone from the shared card vocabulary too",
            rules.contains("internal fun trackerCardOwnedByAnotherProfile(")
        )
        assertTrue(
            "the RECORD half stays: the ownership map is still TorBox's evidence, " +
                "now written once per publish via recordAll",
            home.contains(
                "items\n" +
                    "                .filterNot { item -> isTrackerSourcedCard(item) }"
            ) && home.contains("activeProfileId") && home.contains("recordAll(")
        )
        val apply = home.substringAfter("private fun applyTrackerTitleOwnership(")
            .substringBefore("/**")
        assertTrue(
            "and every card is returned - nothing is filtered off the rail",
            apply.contains("return items") &&
                !apply.contains("filterNot { item ->\n            trackerCard")
        )
    }

    // ── the subtitle ────────────────────────────────────────────────────

    @Test
    fun `a known pair prints behind the action word`() {
        assertEquals(
            "Resume - S2E8",
            upNextTrackerSubtitle(
                prefix = "Resume",
                season = 2,
                episode = 8,
                fallback = "Paused 34%"
            )
        )

        // Half a pair is still a fact: the season is known.
        assertEquals(
            "Up Next - S2",
            upNextTrackerSubtitle(
                prefix = "Up Next",
                season = 2,
                episode = null,
                fallback = "Paused 34%"
            )
        )
    }

    @Test
    fun `an unknown pair keeps the tracker's own line`() {
        // The invented S1/E1 pair used to be concatenated here, so a card whose
        // resolution came back empty read "Up Next - S1E1" for a show the
        // viewer was part-way through. Nothing known: say what the tracker
        // said.
        assertEquals(
            "Paused 34%",
            upNextTrackerSubtitle(
                prefix = "Up Next",
                season = null,
                episode = null,
                fallback = "Paused 34%"
            )
        )
    }

    @Test
    fun `an unknown pair with nothing to fall back to has no subtitle`() {
        // Never a dangling "Up Next - ".
        assertNull(
            upNextTrackerSubtitle(
                prefix = "Up Next",
                season = null,
                episode = null,
                fallback = null
            )
        )
        assertNull(
            upNextTrackerSubtitle(
                prefix = "Up Next",
                season = null,
                episode = null,
                fallback = "   "
            )
        )
    }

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

    private companion object {
        const val HOME_VM = "com/kennyb1201/kbstream/ui/home/HomeViewModel.kt"
        const val HOME_UP_NEXT = "com/kennyb1201/kbstream/ui/home/HomeUpNext.kt"
    }
}
