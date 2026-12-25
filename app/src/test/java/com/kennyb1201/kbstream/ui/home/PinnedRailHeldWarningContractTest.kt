package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.library.EmptyAnswerVerdict
import com.kennyb1201.kbstream.data.library.LibraryHomeRailPin
import com.kennyb1201.kbstream.data.library.LibrarySource
import com.kennyb1201.kbstream.data.library.emptyAnswerVerdict
import com.kennyb1201.kbstream.data.reporting.PinnedRailTrace
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pinned-list held warning (field report, Kenny, 2026-12-25, build
 * 0.9.1022): "i keep getting some pinned lists couldnt be refreshed warning on
 * home", gone a minute later. Held-first paint is by design (F3), so the old
 * warning fired on every cold start while the lists were still loading.
 *
 * Batch A gates it: settled only (A1), failure-held only (A2), older than 24h
 * (A3), silent otherwise (A4). Batch B names the stale lists (B1) and drops a
 * hold after two settled empty answers (B2) while diagnostics keep their shape
 * (B3).
 */
class PinnedRailHeldWarningContractTest {

    private fun pin(name: String) = LibraryHomeRailPin(
        source = LibrarySource.TRAKT_LIST.name,
        id = name,
        name = name
    )

    private fun rail(
        name: String,
        held: Boolean = true,
        reason: String? = PinnedRailTrace.REASON_NULL_ROWS,
        ageMs: Long = HELD_WARNING_MIN_AGE_MS + 1L,
        outcome: String = PinnedRailTrace.OUTCOME_HELD
    ) = LibraryHomeRailUi(
        pin = pin(name),
        items = emptyList(),
        held = held,
        outcome = outcome,
        heldAgeMs = ageMs,
        reason = reason
    )

    private fun state(
        rails: List<LibraryHomeRailUi>,
        settled: Boolean
    ) = LibraryHomeRailsState(
        pins = rails.map { it.pin },
        rails = rails,
        settled = settled
    )

    // ── Batch A ────────────────────────────────────────────────────────────

    @Test
    fun `cold start with healthy pins never warns at any frame`() {
        // 53 healthy pins held-first: the field report's exact shape. The
        // first paint is held by design and must never draw the warning.
        val heldFirst = (1..53).map { rail("List $it", reason = null) }
        val loading = state(heldFirst, settled = false)
        assertTrue("held-first paint must stay silent", heldWarningNames(loading).isEmpty())

        // Even a failure-old rail is silent while the load is still running.
        val inFlight = state(
            (1..53).map { rail("List $it") },
            settled = false
        )
        assertTrue("an in-flight load must stay silent", heldWarningNames(inFlight).isEmpty())

        // Settled with healthy fresh rails draws nothing.
        val settled = state(
            (1..53).map {
                rail(
                    "List $it",
                    held = false,
                    reason = null,
                    ageMs = 0L,
                    outcome = PinnedRailTrace.OUTCOME_LOADED
                )
            },
            settled = true
        )
        assertTrue("a settled healthy load must stay silent", heldWarningNames(settled).isEmpty())
    }

    @Test
    fun `one failing pin with a fresh hold stays silent`() {
        val fresh = state(listOf(rail("Alpha", ageMs = 60_000L)), settled = true)
        assertTrue(heldWarningNames(fresh).isEmpty())
        val exactlyADay = state(
            listOf(rail("Alpha", ageMs = HELD_WARNING_MIN_AGE_MS)),
            settled = true
        )
        assertTrue("only rows that exceed 24h warn", heldWarningNames(exactlyADay).isEmpty())
    }

    @Test
    fun `one failing pin with a hold older than 24h gives one settled warning`() {
        val stale = state(
            listOf(
                rail("Alpha", ageMs = HELD_WARNING_MIN_AGE_MS + 1L),
                rail("Beta", held = false, reason = null, ageMs = 0L)
            ),
            settled = true
        )
        assertEquals(listOf("Alpha"), heldWarningNames(stale))
    }

    @Test
    fun `authoritative empty answers never warn`() {
        listOf(PinnedRailTrace.REASON_EMPTY, PinnedRailTrace.REASON_NO_IDS).forEach { reason ->
            val empty = state(
                listOf(rail("Gone", reason = reason, ageMs = HELD_WARNING_MIN_AGE_MS * 5)),
                settled = true
            )
            assertTrue("$reason is an answer, not a refresh failure", heldWarningNames(empty).isEmpty())
        }
        val filtered = state(
            listOf(
                rail("Kids", reason = PinnedRailTrace.REASON_KIDS),
                rail("Digital", reason = PinnedRailTrace.REASON_DIGITAL),
                rail("Unfiltered", reason = null),
                rail("Fresh", held = false, reason = null)
            ),
            settled = true
        )
        assertTrue("filter answers and unheld rails never warn", heldWarningNames(filtered).isEmpty())
    }

    @Test
    fun `warning names keep pin order and match the settled outcomes`() {
        val railsState = state(
            listOf(
                rail("Alpha"),
                rail("Empty", reason = PinnedRailTrace.REASON_EMPTY),
                rail("Beta"),
                rail("Fresh", held = false, reason = null, ageMs = 0L)
            ),
            settled = true
        )
        val names = heldWarningNames(railsState)
        assertEquals(listOf("Alpha", "Beta"), names)

        // B3: the settled summary already records outcome=held, reason=nullRows
        // and heldAgeMs per pin, so the named warnings are the failure-held
        // stale rails in that same settled state.
        val warned = stableOutcomeNames(railsState)
        assertEquals(names, warned)
    }

    /** Pin names the unchanged diagnostics shape would show as stale failures. */
    private fun stableOutcomeNames(state: LibraryHomeRailsState): List<String> =
        state.rails.filter { rail ->
            rail.outcome == PinnedRailTrace.OUTCOME_HELD &&
                rail.reason == PinnedRailTrace.REASON_NULL_ROWS &&
                rail.heldAgeMs > HELD_WARNING_MIN_AGE_MS
        }.map { it.pin.name }

    @Test
    fun `both Home screens use the settled warning gate and keep their stable item key`() {
        listOf(HOME_TV, HOME_MOBILE).forEach { path ->
            val body = stripComments(read(path))
            assertTrue(
                "$path must gate the held warning through the shared settled rule",
                body.contains("val pinnedRailHeldNames = heldWarningNames(pinnedLibraryRailsState)") &&
                    body.contains("if (pinnedRailHeldNames.isNotEmpty())")
            )
            assertFalse(
                "$path must not draw the warning from any held rail while loading",
                body.contains("rails.any { it.held }")
            )
            assertTrue(
                "$path names the stale lists through the shared one/many helper",
                body.contains("libraryRailHeldNoteLocalized(") &&
                    body.contains("pinnedRailHeldNames")
            )
            assertTrue(
                "$path keeps a keyed status item so the warning appearing or clearing " +
                    "does not disturb the rail keys or the D-pad chain",
                body.contains("item(key = \"library_rail_held\", contentType = \"status\")")
            )
        }
        val loader = read(LOADER)
        assertTrue(
            "the state carries settled to the UI, default false for held-first paint",
            loader.contains("val settled: Boolean = false")
        )
        assertTrue(
            "snapshots only become settled on the final load pass",
            loader.contains("settled = settled") &&
                loader.contains("snapshot(settled = true)")
        )
    }

    @Test
    fun `settled warnings use named one and many strings in every locale`() {
        val locales = listOf("values", "values-de", "values-es", "values-ja")
        locales.forEach { locale ->
            val strings = resFile("$locale/strings.xml").readText()
            assertFalse(
                "$locale must not keep the unnamed held warning as a final state",
                strings.contains("name=\"library_rail_held_note\"")
            )
            listOf("library_rail_held_note_one", "library_rail_held_note_many").forEach { key ->
                assertTrue("$locale missing $key", strings.contains("name=\"$key\""))
            }
            listOf("library_rail_held_note_one", "library_rail_held_note_many").forEach { key ->
                val line = strings.lines().first { it.contains("name=\"$key\"") }
                assertEquals(
                    "$locale $key must keep one name placeholder",
                    1,
                    Regex("%1\\$s").findAll(line).count()
                )
            }
        }
        val status = read(STATUS)
        assertTrue(
            "the shared helper picks one/many by list count, mirroring the unreadable line",
            status.contains("internal fun libraryRailHeldNoteLocalized(names: List<String>)") &&
                status.contains("R.string.library_rail_held_note_one") &&
                status.contains("R.string.library_rail_held_note_many")
        )
        listOf(HOME_TV, HOME_MOBILE).forEach { path ->
            assertTrue(
                "$path draws the named line",
                stripComments(read(path)).contains("libraryRailHeldNoteLocalized(")
            )
        }
    }

    @Test
    fun `batch B2 drops a hold only after two authoritative empty answers`() {
        assertEquals(EmptyAnswerVerdict.KEEP_HOLD, emptyAnswerVerdict(0))
        assertEquals(EmptyAnswerVerdict.DROP_HOLD, emptyAnswerVerdict(1))
        assertEquals(
            "an empty answer is authoritative, not a refresh failure",
            setOf(PinnedRailTrace.REASON_EMPTY, PinnedRailTrace.REASON_NO_IDS),
            HELD_AUTHORITATIVE_EMPTY_REASONS
        )
        val loader = read(LOADER)
        assertTrue(
            "the loader records settled empty answers and removes a cleared hold's rail",
            loader.contains("PinnedRailHoldStore.noteEmptyAnswer(") &&
                loader.contains("dropHeld = true") &&
                loader.contains("rails.remove(pin.key)")
        )
        val store = read(HOLD_STORE)
        assertTrue(
            "the hold carries the consecutive-empty streak and keeps the first empty",
            store.contains("val emptyAnswers: Int = 0") &&
                store.contains("const val EMPTY_ANSWERS_TO_DROP = 2") &&
                store.contains("fun noteEmptyAnswer(")
        )
    }

    @Test
    fun `batch B3 diagnostics keep their shape and name the same stale failures`() {
        PinnedRailTrace.reset()
        try {
            val staleAge = HELD_WARNING_MIN_AGE_MS + 1L
            val railsState = state(
                listOf(
                    rail("Alpha", ageMs = staleAge),
                    rail(
                        "Empty",
                        reason = PinnedRailTrace.REASON_EMPTY,
                        ageMs = HELD_WARNING_MIN_AGE_MS * 3
                    )
                ),
                settled = true
            )
            PinnedRailTrace.record(
                profile = "p1",
                pins = listOf(
                    PinnedRailTrace.PinOutcome(
                        source = LibrarySource.TRAKT_LIST.name,
                        name = "Alpha",
                        id = "Alpha",
                        outcome = PinnedRailTrace.OUTCOME_HELD,
                        rows = 5,
                        heldAgeMs = staleAge,
                        reason = PinnedRailTrace.REASON_NULL_ROWS
                    ),
                    PinnedRailTrace.PinOutcome(
                        source = LibrarySource.TRAKT_LIST.name,
                        name = "Empty",
                        id = "Empty",
                        outcome = PinnedRailTrace.OUTCOME_HELD,
                        rows = 3,
                        heldAgeMs = HELD_WARNING_MIN_AGE_MS * 3,
                        reason = PinnedRailTrace.REASON_EMPTY
                    )
                ),
                prunedLast = 0
            )
            val lines = PinnedRailTrace.lines()
            assertEquals(
                "the settled summary keeps its existing shape",
                "pinned-rails: profile=p1 pins=2 bingecat=0 loaded=0 held=2 hidden=0 " +
                    "unreadable=0 empty=0 prunedLast=0",
                lines.first()
            )
            val diagnosedNames = lines.drop(1)
                .filter { line ->
                    val age = Regex("heldAgeMs=(\\d+)").find(line)
                        ?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                    line.contains("outcome=held") &&
                        line.contains("reason=${PinnedRailTrace.REASON_NULL_ROWS}") &&
                        age > HELD_WARNING_MIN_AGE_MS
                }
                .map { line ->
                    Regex("name=\"([^\"]+)\"").find(line)?.groupValues?.get(1).orEmpty()
                }
            assertEquals(
                "warned names equal the failure-held stale pins in diagnostics",
                diagnosedNames,
                heldWarningNames(railsState)
            )
        } finally {
            PinnedRailTrace.reset()
        }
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

    private fun resFile(relative: String): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/res/$relative")
                if (candidate.isFile) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("resource not found: $relative")
    }

    private fun stripComments(text: String): String =
        text.lineSequence()
            .joinToString("\n") { line ->
                val marker = line.indexOf("//")
                if (marker < 0) line else line.substring(0, marker)
            }

    private companion object {
        const val BASE = "com/kennyb1201/kbstream"
        const val LOADER = "$BASE/ui/home/LibraryHomeRailLoader.kt"
        const val STATUS = "$BASE/ui/home/LibraryHomeRailStatus.kt"
        const val HOME_TV = "$BASE/ui/home/HomeScreen.kt"
        const val HOME_MOBILE = "$BASE/ui/mobile/HomeScreenMobile.kt"
        const val HOLD_STORE = "$BASE/data/library/PinnedRailHoldStore.kt"
    }
}
