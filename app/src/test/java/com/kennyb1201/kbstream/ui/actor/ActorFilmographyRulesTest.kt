package com.kennyb1201.kbstream.ui.actor

import com.kennyb1201.kbstream.data.tmdb.TmdbCombinedCredits
import com.kennyb1201.kbstream.data.tmdb.TmdbPersonCredit
import com.kennyb1201.kbstream.data.tmdb.TmdbPersonDetail
import com.kennyb1201.kbstream.data.tmdb.personCreditCeilingKey
import com.kennyb1201.kbstream.data.tmdb.personCreditKeptByCeiling
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The actor filmography's rules, unit-tested directly.
 *
 * The rules live in pure top-level functions on purpose (see the rules block at
 * the bottom of ActorViewModel.kt): the ViewModel wants an Application, so the
 * deep dive's strongest findings - the crew section, the one-card-per-title
 * collapse, and the word-bounded talk/variety demotion - could not otherwise be
 * exercised without a device. No ViewModel, no Context, no Compose: just the
 * credits.
 */
class ActorFilmographyRulesTest {

    // ── C1: the crew section ─────────────────────────────────────────────

    @Test
    fun `the crew filmography keeps directing and writing and drops other jobs`() {
        val crew = listOf(
            credit(id = 1, title = "Dune", mediaType = "movie", department = "Directing", job = "Director"),
            credit(id = 2, title = "Arrival", mediaType = "movie", department = "Writing", job = "Screenplay"),
            credit(
                id = 3,
                title = "Blade Runner 2049",
                mediaType = "movie",
                department = "Camera",
                job = "Director of Photography"
            ),
            credit(id = 4, title = "Some Show", mediaType = "tv", department = "Production", job = "Producer")
        )

        assertEquals(
            "only the DIRECTING and WRITING credits are the work a director or " +
                "writer tapped from Detail's people rail came to see",
            setOf(1, 2),
            sortedCrewFilmography(crew).map { it.id }.toSet()
        )
    }

    @Test
    fun `a cast credit is not a crew credit`() {
        val cast = listOf(
            credit(id = 11, title = "Arrival", mediaType = "movie", character = "Louise Banks")
        )

        assertTrue(
            "a performer with no crew credits has an empty crew section, not a " +
                "copy of their acting work",
            sortedCrewFilmography(cast).isEmpty()
        )
    }

    // ── C4: one card per title ───────────────────────────────────────────

    @Test
    fun `a dual-role credit collapses to one card per title`() {
        val credits = listOf(
            credit(id = 121, title = "The Lion King", mediaType = "movie", character = "Simba"),
            credit(id = 121, title = "The Lion King", mediaType = "movie", character = "Young Simba"),
            credit(id = 278, title = "The Shawshank Redemption", mediaType = "movie", character = "Andy")
        )

        val sorted = sortedCastFilmography(credits)

        assertEquals(
            "TMDB carries one cast entry per (title, character), so a performer " +
                "with two roles in one film arrived twice and the page drew two " +
                "identical cards; the page draws a title once",
            2,
            sorted.size
        )
        assertEquals(
            "and the surviving card is still The Lion King, keyed by media type + title",
            setOf("movie:121", "movie:278"),
            sorted.map { actorCreditItemId(it) }.toSet()
        )
        assertEquals(
            "the collapsed card shows the alphabetically-first character on a " +
                "total tie, so the role it draws is deterministic",
            "Simba",
            sorted.single { it.id == 121 }.character
        )
    }

    @Test
    fun `two different roles in one title are one card`() {
        val credits = listOf(
            credit(id = 121, title = "The Lion King", mediaType = "movie", character = "Simba"),
            credit(id = 121, title = "The Lion King", mediaType = "movie", character = "Young Simba")
        )

        assertEquals(
            "the collapse is by title, not by role: distinct roles share a card",
            1,
            sortedCastFilmography(credits).size
        )
    }

    @Test
    fun `four roles in one series draw one card and keep the winner`() {
        // Hugh Laurie in Blackadder: TMDB holds four characters for the title.
        val credits = listOf(
            credit(id = 119, title = "Blackadder", mediaType = "tv", character = "Simon Partridge"),
            credit(id = 119, title = "Blackadder", mediaType = "tv", character = "Prince Ludwig"),
            credit(id = 119, title = "Blackadder", mediaType = "tv", character = "Prince George"),
            credit(id = 119, title = "Blackadder", mediaType = "tv", character = "Lt. George")
        )

        val sorted = sortedCastFilmography(credits)

        assertEquals("one card per title", 1, sorted.size)
        assertEquals(
            "on a total tie the alphabetically-first role wins, whatever order " +
                "TMDB delivered the payload in",
            "Lt. George",
            sorted.single().character
        )
    }

    @Test
    fun `a dramatic role beats a demoted talk role for the same title's card`() {
        val credits = listOf(
            credit(id = 7, title = "Blackadder", mediaType = "tv", character = "Self"),
            credit(id = 7, title = "Blackadder", mediaType = "tv", character = "Lt. George")
        )

        val sorted = sortedCastFilmography(credits)

        assertEquals("one card", 1, sorted.size)
        assertEquals(
            "the ranking decides the survivor before the alphabetical tiebreak " +
                "is reached: the shared BYW talk/self rule sinks the Self role " +
                "720 points below the dramatic role, though it sorts first",
            "Lt. George",
            sorted.single().character
        )
    }

    @Test
    fun `collapsed cast cards and the crew rows all carry unique item ids`() {
        val cast = listOf(
            credit(id = 121, title = "The Lion King", mediaType = "movie", character = "Simba"),
            credit(id = 121, title = "The Lion King", mediaType = "movie", character = "Young Simba"),
            // Same numeric id, other medium: the mediaType prefix keeps it apart.
            credit(id = 121, title = "The Lion King Show", mediaType = "tv", character = "Simba"),
            credit(id = 278, title = "The Shawshank Redemption", mediaType = "movie", character = "Andy")
        )
        val sorted = sortedCastFilmography(cast)
        assertEquals("a film and a series sharing an id are separate cards", 3, sorted.size)
        // The movies and TV rails are separate LazyRows, so keys are scoped per
        // rail: uniqueness has to hold within each media type, not across both.
        sorted.groupBy { it.mediaType }.forEach { (mediaType, rail) ->
            val ids = rail.map { actorCreditItemId(it) }
            assertEquals(
                "no two $mediaType cards may share a rail key",
                ids.size,
                ids.toSet().size
            )
        }

        val crew = listOf(
            credit(id = 593329, title = "Dune", mediaType = "movie", department = "Directing", job = "Director"),
            credit(id = 593329, title = "Dune", mediaType = "movie", department = "Writing", job = "Writer")
        )
        val mergedCrew = sortedCrewFilmography(crew)
        val crewIds = mergedCrew.map { actorCreditItemId(it) }
        assertEquals("directed + wrote one title is one merged card", 1, crewIds.size)
        assertEquals("movie:593329:Director+Writer", crewIds.single())
        assertEquals("Director \u00b7 Writer", mergedCrew.single().job)
        assertEquals(listOf("Director", "Writer"), mergedCrew.single().crewJobs)
        assertEquals(crewIds.size, crewIds.toSet().size)
    }

    @Test
    fun `director writer and screenplay on one title merge into one card`() {
        val crew = listOf(
            credit(id = 593329, title = "Dune", mediaType = "movie", department = "Directing", job = "Director"),
            credit(id = 593329, title = "Dune", mediaType = "movie", department = "Writing", job = "Writer"),
            credit(id = 593329, title = "Dune", mediaType = "movie", department = "Writing", job = "Screenplay")
        )

        val merged = sortedCrewFilmography(crew)

        assertEquals("triple job title paints once", 1, merged.size)
        assertEquals("Director \u00b7 Writer", merged.single().job)
        assertEquals("movie:593329:Director+Writer", actorCreditItemId(merged.single()))
    }

    @Test
    fun `a screenplay-only credit canonicalizes to Writer and keeps its original display label`() {
        val screenplay = credit(
            id = 2,
            title = "Arrival",
            mediaType = "movie",
            department = "Writing",
            job = "Screenplay"
        )

        val crew = sortedCrewFilmography(listOf(screenplay))

        assertEquals(1, crew.size)
        assertEquals("Writer", actorCreditItemId(crew.single()).substringAfterLast(':'))
        assertEquals("Screenplay", crew.single().job)
        assertEquals(listOf("Writer"), crew.single().crewJobs)
    }

    @Test
    fun `department-only strays never land on the crew rail unlabelled`() {
        val strays = listOf(
            credit(id = 1, title = "A", mediaType = "movie", department = "Directing", job = "Assistant Director"),
            credit(id = 2, title = "B", mediaType = "movie", department = "Writing", job = "Novel"),
            credit(id = 3, title = "C", mediaType = "movie", department = "Directing", job = "Script Supervisor")
        )

        assertTrue(sortedCrewFilmography(strays).isEmpty())
        assertTrue(strays.all { !it.isDirectingOrWritingCrew() })
    }

    @Test
    fun `crew talk-back and menu labels name person job and title`() {
        val merged = sortedCrewFilmography(
            listOf(
                credit(id = 593329, title = "Dune", mediaType = "movie", department = "Directing", job = "Director"),
                credit(id = 593329, title = "Dune", mediaType = "movie", department = "Writing", job = "Screenplay")
            )
        ).single()

        assertEquals("Director \u00b7 Writer", actorCreditCaption(merged))
        val description = actorCreditContentDescription("Denis Villeneuve", merged)
        assertTrue(description.contains("Denis Villeneuve"))
        assertTrue(description.contains("Dune"))
        assertTrue(description.contains("Director \u00b7 Writer"))
        assertEquals("Dune \u2014 Director \u00b7 Writer", actorCreditMenuTitle(merged))
        val cast = credit(id = 4, title = "Arrival", mediaType = "movie", character = "Louise Banks")
        assertEquals("Arrival \u00b7 Louise Banks", actorCreditContentDescription("Amy Adams", cast))
        assertEquals("Louise Banks", actorCreditCaption(cast))
    }

    @Test
    fun `actor card description names title year and character in one stop`() {
        val cast = credit(
            id = 4,
            title = "Arrival",
            mediaType = "movie",
            character = "Louise Banks"
        ).copy(releaseDate = "2016-11-11")

        assertEquals(
            "the card's TalkBack stop carries title, year and character together",
            "Arrival \u00b7 2016 \u00b7 Louise Banks",
            actorCreditContentDescription("Amy Adams", cast)
        )
    }

    @Test
    fun `actor credit media type canonicalizes tv and series`() {
        assertEquals("series", actorCreditMediaType(credit(id = 1, mediaType = "tv")))
        assertEquals("series", actorCreditMediaType(credit(id = 1, mediaType = "series")))
        assertEquals("movie", actorCreditMediaType(credit(id = 1, mediaType = "movie")))
        assertEquals("series", actorCreditMediaType(credit(id = 1, mediaType = null), "series"))
    }

    @Test
    fun `a pressed-title entry key matches the actor crew card for that title`() {
        val merged = sortedCrewFilmography(
            listOf(
                credit(id = 593329, title = "Dune", mediaType = "movie", department = "Directing", job = "Director"),
                credit(id = 593329, title = "Dune", mediaType = "movie", department = "Writing", job = "Writer")
            )
        ).single()
        val key = actorTitleEntryKey("movie", 593329)

        assertTrue(actorCreditEntryKeyMatches(merged, key))
        assertTrue(actorCreditEntryKeyMatches(merged, actorCreditItemId(merged)))
        assertFalse(actorCreditEntryKeyMatches(merged, actorTitleEntryKey("tv", 593329)))
    }

    // ── S1: the return target names the title ────────────────────────────

    @Test
    fun `the item id is the title, so the role no longer keys a cast card`() {
        val first = credit(id = 121, title = "The Lion King", mediaType = "movie", character = "Simba")
        val second = credit(id = 121, title = "The Lion King", mediaType = "movie", character = "Young Simba")

        assertEquals(
            "there is one card per title now, and its id carries the media type, not the role",
            "movie:121",
            actorCreditItemId(first)
        )
        assertEquals(
            "and the role the payload happened to deliver with does not change it",
            actorCreditItemId(first),
            actorCreditItemId(second)
        )
    }

    @Test
    fun `a return target recorded for a role before the collapse finds no card`() {
        val collapsed = sortedCastFilmography(
            listOf(
                credit(id = 121, title = "The Lion King", mediaType = "movie", character = "Simba"),
                credit(id = 121, title = "The Lion King", mediaType = "movie", character = "Young Simba")
            )
        )

        assertEquals(
            "a record made before the upgrade names a role the rail no longer " +
                "keys on, so the page falls through to its recorded position",
            -1,
            collapsed.indexOfFirst { actorCreditItemId(it) == "movie:121:Young Simba" }
        )
    }

    @Test
    fun `a crew credit's item id carries its job`() {
        val director = credit(id = 1, title = "Dune", mediaType = "movie", department = "Directing", job = "Director")

        assertEquals("movie:1:Director", actorCreditItemId(director))
    }

    // ── C5/H1: shared BYW talk/self demotion ────────────────────────────

    @Test
    fun `a dramatic show is not demoted by a substring of its name`() {
        assertFalse(
            "\"Ghosts\" contains \"host\" as a substring, never as a word",
            talk("tv", "Ghosts", "Samantha")
        )
        assertFalse(
            "\"The Newsroom\" contains \"news\" only inside \"newsroom\"",
            talk("tv", "The Newsroom", "Will McAvoy")
        )
        assertFalse(
            "\"NewsRadio\" likewise",
            talk("tv", "NewsRadio", "Dave Nelson")
        )
    }

    @Test
    fun `a dramatic role credited as Guest is not a talk-show cameo`() {
        assertFalse(
            "a guest role in a drama is acting work and must not sink below it",
            talk("tv", "The Last of Us", "Guest")
        )
    }

    @Test
    fun `an actual talk or variety appearance still demotes`() {
        assertTrue(
            "BYW's unscripted TV genre gate marks a talk-show guest",
            talk("tv", "The Tonight Show", "Guest", listOf(10767))
        )
        assertTrue(
            "a Self role is demoted even when the genre list is absent",
            talk("tv", "Late Night with Seth Meyers", "Self")
        )
        assertTrue(
            "a news genre is part of the same unscripted gate",
            talk("tv", "The Daily Show", "Guest", listOf(10763))
        )
        assertTrue("Himself is the shared self-appearance rule", talk("tv", "Great Host", "Himself"))
    }

    @Test
    fun `self appearances demote films while an acted film is untouched`() {
        assertFalse(
            "a film named The Host with a played role is acting work",
            talk("movie", "The Host", "Hero")
        )
        assertTrue(
            "a film credit where the person plays Himself is a self appearance",
            talk("movie", "The Host", "Himself")
        )
    }

    // ── C6: the rail key a dual-role row needs ───────────────────────────

    @Test
    fun `a crew credit is named by its job, not by its empty character`() {
        val director = credit(id = 593329, title = "Dune", mediaType = "movie", department = "Directing", job = "Director")
        val writer = credit(id = 593329, title = "Dune", mediaType = "movie", department = "Writing", job = "Writer")

        assertEquals(
            "the key of a crew row is media type + id plus job",
            "movie:593329:Director",
            actorCreditItemId(director)
        )
        assertNotEquals(
            "one person who directed and wrote one title is two rows, and keyed " +
                "by character alone they were one key - the duplicate key that " +
                "closed the app (Sentry ANDROID-1D, Key \"credit:593329:\")",
            actorCreditItemId(director),
            actorCreditItemId(writer)
        )
    }

    @Test
    fun `a cast credit is named by its media type and title id`() {
        val role = credit(id = 1, title = "Arrival", mediaType = "movie", character = "Louise Banks")
        assertEquals("movie:1", actorCreditItemId(role))
    }

    @Test
    fun `a film and a series with the same id and job keep distinct crew identities`() {
        val film = credit(
            id = 550,
            title = "Same Number Film",
            mediaType = "movie",
            department = "Directing",
            job = "Director"
        )
        val series = credit(
            id = 550,
            title = "Same Number Series",
            mediaType = "tv",
            department = "Directing",
            job = "Director"
        )
        val crew = sortedCrewFilmography(listOf(film, series))

        assertEquals("both media types compose side by side", 2, crew.size)
        assertEquals(
            "and return-focus identity cannot confuse the film with the series",
            setOf("movie:550:Director", "series:550:Director"),
            crew.map { actorCreditItemId(it) }.toSet()
        )
    }

    // ── D-1: the header's top work falls back to the crew list ──────────

    @Test
    fun `top work is the best cast credit when there is one`() {
        val person = person(
            cast = listOf(credit(id = 1, title = "Arrival", mediaType = "movie", character = "Louise Banks")),
            crew = listOf(
                credit(id = 2, title = "Dune", mediaType = "movie", department = "Directing", job = "Director")
            )
        )

        assertEquals(
            "a cameo still wins the slot - crew fills the header only where it was " +
                "EMPTY, so no mostly-cast page changes (decision D-1)",
            1,
            topWorkCreditFor(person)?.id
        )
    }

    @Test
    fun `a pure director's top work is the first card of their crew rail`() {
        val crew = listOf(
            credit(id = 7, title = "Arrival", mediaType = "movie", department = "Directing", job = "Director"),
            credit(id = 8, title = "Dune", mediaType = "movie", department = "Writing", job = "Screenplay"),
            credit(
                id = 9,
                title = "Blade Runner 2049",
                mediaType = "movie",
                department = "Camera",
                job = "Director of Photography"
            )
        )

        assertEquals(
            "the header must name the work the DIRECTING & WRITING rail below " +
                "already proves, by the same ranking (decision D-1)",
            sortedCrewFilmography(crew).first().id,
            topWorkCreditFor(person(crew = crew))?.id
        )
    }

    @Test
    fun `a person with neither cast nor crew gets no top work`() {
        assertNull(
            "the bare header is right where there is nothing to name (the D3 page)",
            topWorkCreditFor(person())
        )
    }

    // ── D-2: the "Known for" line names the job for a crew credit ───────

    @Test
    fun `a crew credit names its job in the known-for line`() {
        val director = credit(
            id = 1,
            title = "Dune",
            mediaType = "movie",
            department = "Directing",
            job = "Director"
        )

        assertEquals(
            "a director's page must not read as if they were known for acting in " +
                "the title (decision D-2)",
            "Known for Dune \u2014 Director",
            actorKnownForLine(director)
        )
        assertEquals(
            "and the phone's half of the shared rule is the same words",
            "Dune \u2014 Director",
            actorKnownForTitle(director)
        )
    }

    @Test
    fun `a cast credit keeps the line exactly as it was`() {
        val actor = credit(id = 2, title = "Arrival", mediaType = "movie", character = "Louise Banks")

        assertEquals(
            "no job to name, so the line is byte-identical to before the fix",
            "Known for Arrival",
            actorKnownForLine(actor)
        )
        assertEquals("Arrival", actorKnownForTitle(actor))
    }

    @Test
    fun `a credit with no title still falls back to Top work`() {
        assertEquals(
            "the fallback the TV line always had, now shared with the phone",
            "Known for Top work",
            actorKnownForLine(credit(id = 3, mediaType = "tv"))
        )
    }

    // ── Batch C: filtered header, only-show language, shared ceiling keys ──

    @Test
    fun `the visible header top work comes from the filtered rails`() {
        val english = credit(
            id = 1,
            title = "Arrival",
            mediaType = "movie",
            character = "Louise Banks"
        ).copy(originalLanguage = "en")
        val spanish = credit(
            id = 2,
            title = "El secreto",
            mediaType = "movie",
            character = "Alguien"
        ).copy(originalLanguage = "es")
        val director = credit(
            id = 3,
            title = "Dune",
            mediaType = "movie",
            department = "Directing",
            job = "Director"
        ).copy(originalLanguage = "en")

        assertEquals(
            "the header names the first surviving cast credit, not a hidden/filtered one",
            1,
            actorVisibleTopWorkCredit(listOf(english), listOf(director))?.id
        )
        assertNull(
            "when hidden/only-show empties every rail, both header line and backdrop go empty",
            actorVisibleTopWorkCredit(emptyList(), emptyList())
        )
        assertTrue("a Spanish-only credit is dropped while only-show is on",
            !actorCreditAllowedByOnlyShowLanguage(spanish, "en"))
        assertTrue("an English credit passes an English only-show gate",
            actorCreditAllowedByOnlyShowLanguage(english, "en"))
        assertTrue("only-show off keeps every language",
            actorCreditAllowedByOnlyShowLanguage(spanish, null))
        assertTrue("an unknown original language stays fail-open as today",
            actorCreditAllowedByOnlyShowLanguage(credit(id = 4, mediaType = "movie"), "es"))
    }

    @Test
    fun `person ceiling keys dedupe by media type and id not raw job`() {
        val movieCast = credit(id = 550, title = "Fight Club", mediaType = "movie", character = "Tyler")
        val movieCrew = credit(id = 550, title = "Fight Club", mediaType = "movie", job = "Writer")
        val seriesSameId = credit(id = 550, title = "Other Show", mediaType = "tv", character = "Guest")
        val unknownType = credit(id = 550, title = "Unknown", mediaType = null)

        assertEquals("movie 550 and series 550 are distinct titles",
            "movie:550" to "series:550",
            personCreditCeilingKey(movieCast) to personCreditCeilingKey(seriesSameId))
        assertEquals("cast and crew on one title share one certification key",
            personCreditCeilingKey(movieCast), personCreditCeilingKey(movieCrew))
        assertNull("a credit with no media type has no fetch key", personCreditCeilingKey(unknownType))
        assertFalse("unknown-type credits stay fail-closed on strict kids ceilings",
            personCreditKeptByCeiling(unknownType, setOf("movie:550"), keepUnknown = false))
    }

    // ── Batch F5: in-page filmography sort ───────────────────────────────

    @Test
    fun `default sort keeps today's popularity order byte-identical`() {
        val cast = listOf(
            credit(id = 1, title = "Quiet Film", mediaType = "movie", releaseDate = "1999-01-01"),
            credit(id = 2, title = "Huge Film", mediaType = "movie", releaseDate = "2020-01-01").copy(popularity = 900.0, voteCount = 900)
        )
        val ranked = sortedCastFilmography(cast)

        assertEquals(
            "DEFAULT must return the existing order untouched",
            ranked,
            actorSortedFilmography(ranked, ActorFilmographySort.DEFAULT)
        )
        assertEquals("the popularity winner stays first", 2, ranked.first().id)
    }

    @Test
    fun `year sort orders newest first and title breaks a year tie`() {
        val cast = listOf(
            credit(id = 1, title = "Older", mediaType = "movie", releaseDate = "1994-06-01"),
            credit(id = 2, title = "Zulu", mediaType = "movie", releaseDate = "2020-05-01"),
            credit(id = 3, title = "Alpha", mediaType = "movie", releaseDate = "2020-02-01"),
            credit(id = 4, title = "Unknown Year", mediaType = "movie")
        )
        val sorted = actorSortedFilmography(sortedCastFilmography(cast), ActorFilmographySort.YEAR)

        assertEquals(
            "newest year first, then title, with a missing year last",
            listOf(3, 2, 1, 4),
            sorted.map { it.id }
        )
    }

    @Test
    fun `title sort is case-insensitive and breaks ties by newest year`() {
        val cast = listOf(
            credit(id = 1, title = "zebra", mediaType = "movie", releaseDate = "1990-01-01"),
            credit(id = 2, title = "Alpha", mediaType = "movie", releaseDate = "2000-01-01"),
            credit(id = 3, title = "alpha", mediaType = "movie", releaseDate = "2021-01-01")
        )
        val sorted = actorSortedFilmography(sortedCastFilmography(cast), ActorFilmographySort.TITLE)

        assertEquals(
            "same title text keeps the newer credit first",
            listOf(3, 2, 1),
            sorted.map { it.id }
        )
    }

    @Test
    fun `sorting keeps the collapsed cast card and merged crew card intact`() {
        val cast = listOf(
            credit(id = 121, title = "The Lion King", mediaType = "movie", character = "Simba", releaseDate = "1994-06-15"),
            credit(id = 121, title = "The Lion King", mediaType = "movie", character = "Young Simba", releaseDate = "1994-06-15"),
            credit(id = 278, title = "Zulu Dawn", mediaType = "movie", character = "Extra", releaseDate = "2024-01-01")
        )
        val crew = listOf(
            credit(id = 1, title = "Zulu", mediaType = "movie", job = "Director", releaseDate = "2010-01-01"),
            credit(id = 1, title = "Zulu", mediaType = "movie", job = "Writer", releaseDate = "2010-01-01")
        )
        val yearCast = actorSortedFilmography(sortedCastFilmography(cast), ActorFilmographySort.YEAR)
        val titleCrew = actorSortedFilmography(sortedCrewFilmography(crew), ActorFilmographySort.TITLE)

        assertEquals("one card per title survives every sort", 2, yearCast.size)
        assertEquals(
            "the surviving cast role is unchanged by the sort",
            "Simba",
            yearCast.single { it.id == 121 }.character
        )
        assertEquals("one merged crew card survives every sort", 1, titleCrew.size)
        assertEquals("the merged crew caption is unchanged by the sort", "Director · Writer", titleCrew.single().job)
        assertEquals(
            "the same set of title identities is painted under every sort",
            sortedCastFilmography(cast).map { actorCreditItemId(it) }.toSet(),
            yearCast.map { actorCreditItemId(it) }.toSet()
        )
    }

    @Test
    fun `sort choice is session-scoped per profile`() {
        ActorFilmographySortSession.remember("profile-f-alpha", ActorFilmographySort.TITLE)

        assertEquals(
            "a profile's chosen sort is remembered for the session",
            ActorFilmographySort.TITLE,
            ActorFilmographySortSession.sortFor("profile-f-alpha")
        )
        assertEquals(
            "another profile starts at DEFAULT",
            ActorFilmographySort.DEFAULT,
            ActorFilmographySortSession.sortFor("profile-f-beta")
        )
        assertEquals(
            "a fresh key is DEFAULT",
            ActorFilmographySort.DEFAULT,
            ActorFilmographySortSession.sortFor("profile-f-fresh-${System.nanoTime()}")
        )
    }

    // ── helpers ──────────────────────────────────────────────────────────

    private fun person(
        cast: List<TmdbPersonCredit> = emptyList(),
        crew: List<TmdbPersonCredit> = emptyList()
    ): TmdbPersonDetail = TmdbPersonDetail(
        id = 1,
        name = "Test Person",
        combinedCredits = TmdbCombinedCredits(cast = cast, crew = crew)
    )

    private fun talk(
        mediaType: String,
        title: String,
        character: String,
        genreIds: List<Int>? = null
    ): Boolean =
        credit(id = 1, title = title, mediaType = mediaType, character = character)
            .copy(genreIds = genreIds)
            .isTalkOrVarietyCredit()

    private fun credit(
        id: Int,
        title: String? = null,
        mediaType: String? = null,
        character: String? = null,
        department: String? = null,
        job: String? = null,
        releaseDate: String? = null,
        firstAirDate: String? = null
    ): TmdbPersonCredit = TmdbPersonCredit(
        id = id,
        title = title,
        mediaType = mediaType,
        character = character,
        department = department,
        job = job,
        releaseDate = releaseDate,
        firstAirDate = firstAirDate
    )
}
