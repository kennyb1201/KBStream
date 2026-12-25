package com.kennyb1201.kbstream.ui.library

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The cross-form twin fold (spec 2026-11-29, audit G15), pinned where it is wired.
 *
 * One show can reach the calendar as `tt…` from Simkl or local history and as
 * `tmdb:<n>` from Trakt. The month always displayed one row (it folds by canonical
 * `tmdb:` id), but the pair spent TWO of the 300 tier-2 slots - and near the cap
 * that pushed a real show past the round-robin cut, so it never reached the month
 * builder at all.
 *
 * There is no device in CI and the ViewModel is an `AndroidViewModel`, so the
 * arithmetic is covered by [LibraryCalendarTest] and the WIRING is pinned here:
 * where the fold runs, what it resolves through, and what it must not do.
 */
class LibraryCalendarTwinFoldContractTest {

    // ── the placement: after the reads, before either counting function ──────

    @Test
    fun `the fold runs after the six reads and before both counting functions`() {
        val load = section(
            source(VIEW_MODEL),
            "private suspend fun loadShowIds(",
            "showsLoadedAt = System.currentTimeMillis()"
        )

        val foldAt = load.indexOf("val folded = foldCalendarSpellings(")
        val priorityAt = load.indexOf("priorityIds = calendarPriorityIds(")
        val candidatesAt = load.indexOf("showIds = calendarCandidates(")

        assertTrue("the fold must be in loadShowIds", foldAt >= 0)
        assertTrue(
            "it runs AFTER the six reads - the last of them is the BingeCat snapshot",
            load.indexOf("val bingeCatSnapshot") in 0 until foldAt
        )
        assertTrue(
            "and BEFORE the priority count, which is before the cap count: both are " +
                "fed the fold's answer, so neither can see a twin",
            priorityAt > foldAt && candidatesAt > priorityAt
        )

        val call = section(
            load,
            "val folded = foldCalendarSpellings(",
            "// The fold resolves every distinct spelling"
        )
        assertTrue(
            "the priority input and all five tier-2 lists go in together - one map, " +
                "or a twin from two different sources stays two shows",
            call.contains("sources = listOf(local, simkl, mdbList, trakt, bingecat, watchlistMovies)") &&
                call.contains("priority = simklPriority + caughtUp")
        )
    }

    @Test
    fun `both counting functions take the folded inputs`() {
        val load = section(
            source(VIEW_MODEL),
            "private suspend fun loadShowIds(",
            "showsLoadedAt = System.currentTimeMillis()"
        )

        assertTrue(
            "the priority set is built from the folded shows",
            load.contains("calendarPriorityIds(folded.priority)")
        )

        val candidates = load.substringAfter("showIds = calendarCandidates(", "")
        assertTrue(
            "and the capped tail is built from the folded lists - the cap is where " +
                "the twin cost a real show",
            candidates.contains("sources = folded.sources,") &&
                candidates.contains("cap = MAX_CALENDAR_SHOWS,") &&
                candidates.contains("priority = priorityIds")
        )
        assertFalse(
            "a raw list must not reach calendarCandidates any more",
            candidates.contains("listOf(local, simkl, mdbList, trakt, bingecat)")
        )
    }

    @Test
    fun `the fold reuses detailFor, so a twin costs no extra lookup`() {
        val fold = section(
            source(VIEW_MODEL),
            "private suspend fun foldCalendarSpellings(",
            "/** The folded inputs a show-set load hands to the two counting functions. */"
        )

        assertTrue(
            "every spelling is resolved by the calendar's OWN resolver, whose answers " +
                "the month build then reads from the same cache",
            fold.contains("detailFor(id, generation)")
        )
        assertFalse(
            "no new resolver and no new endpoint may appear for this",
            fold.contains("resolveImdbId") ||
                fold.contains("searchShow") ||
                fold.contains("getDetailByTmdbId") ||
                fold.contains("fetchEnrichedMeta")
        )
        assertTrue(
            "and the lookups are bounded by the month build's own permit count, so a " +
                "300-show set does not open 300 requests at once",
            fold.contains("Semaphore(CALENDAR_CONCURRENCY)")
        )
        assertTrue(
            "each distinct spelling is asked about ONCE",
            fold.contains("wanted += it") && fold.contains("LinkedHashSet<String>()")
        )
        val afterFold = section(
            source(VIEW_MODEL),
            "val folded = foldCalendarSpellings(",
            "priorityIds = calendarPriorityIds(folded.priority)"
        )
        assertTrue(
            "a generation change during the fold owns the set now, so its answer is " +
                "dropped rather than landed",
            afterFold.contains("generation != showSetGeneration") &&
                afterFold.contains("return generation")
        )
    }

    @Test
    fun `a failed or empty lookup keeps the show's one slot`() {
        val resolve = section(
            source(VIEW_MODEL),
            "private suspend fun resolveCalendarTwinKeys(",
            "/** The folded inputs a show-set load hands to the two counting functions. */"
        )

        assertTrue(
            "getOrNull collapses a failure and a null detail into the one answer that " +
                "matters: nothing was proven, so no canonical key is invented",
            resolve.contains("id to detailFor(id, generation).getOrNull()")
        )
        val fold = section(
            source(VIEW_MODEL),
            "private suspend fun foldCalendarSpellings(",
            "// ONE map for the whole set"
        )
        assertTrue(
            "and only a real TMDB number becomes a canonical key",
            fold.contains("val number = detail?.id?.takeIf { it > 0 }") &&
                fold.contains("canonical[id] =") &&
                fold.contains("\"tmdb:\$number\"")
        )
    }

    @Test
    fun `the 300 cap and the priority exemption are untouched`() {
        val rules = source(RULES)

        assertTrue(
            "the cap is still the caller's number, applied to the tier-2 tail only",
            rules.contains("internal fun calendarCandidates(") &&
                rules.contains("if (out.size - priority.size >= cap) return out.toList()")
        )
        assertTrue(
            "the assumed value is unchanged",
            source(VIEW_MODEL).contains("showIds = calendarCandidates(") &&
                source(VIEW_MODEL).contains("cap = MAX_CALENDAR_SHOWS,")
        )
        assertTrue(
            "the fold keeps first-seen order, so round-robin stays source-fair",
            rules.contains("val first = firstFor.getOrPut(twinKey(id, canonicalOf)) { id }")
        )
        assertEquals(
            "and an unresolvable spelling is keyed by itself, never by a guessed twin",
            "tt15203646",
            calendarSpellingKey("tt15203646")
        )
        assertEquals(
            "while the two spellings one number has are one key without a lookup",
            calendarSpellingKey("tmdb:130853"),
            calendarSpellingKey("130853")
        )
    }

    // ── the sources ─────────────────────────────────────────────────────────

    private fun section(src: String, from: String, to: String): String {
        val start = src.indexOf(from)
        assertTrue("missing landmark: $from", start >= 0)
        val rest = src.substring(start + from.length)
        val end = rest.indexOf(to)
        assertTrue("missing landmark after $from", end >= 0)
        return rest.substring(0, end)
    }

    private fun source(path: String): String {
        val file = File(findSourceRoot(), path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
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

    private companion object {
        const val VIEW_MODEL =
            "com/kennyb1201/kbstream/ui/library/LibraryCalendarViewModel.kt"
        const val RULES =
            "com/kennyb1201/kbstream/ui/library/LibraryCalendarRules.kt"
    }
}
