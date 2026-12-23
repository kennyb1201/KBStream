package com.kennyb1201.kbstream.ui.sports

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The DIVISION half of the standings, pinned where it can be seen.
 *
 * The NFL, NBA, MLB and the NHL publish two tables for the same season: the
 * conferences (ESPN's default standings document) and the divisions (`level=3`).
 * The hub reads both, holds them apart and offers a switch between them; a league
 * that publishes only one table never sees the switch.
 *
 * There is no TV or phone in CI and these bodies want a ViewModel, a live tick
 * and ESPN data, so - like the hub's other contracts - the wiring is read out of
 * the source. The parse and the request itself are driven for real in
 * EspnSportsRepositoryTest.
 */
class SportsDivisionStandingsContractTest {

    private fun flat(relative: String): String =
        source(relative).replace(Regex("\\s+"), " ")

    private val hub: String by lazy { flat(HUB) }
    private val model: String by lazy { flat(VIEW_MODEL) }
    private val repository: String by lazy { flat(REPOSITORY) }
    private val mobile: String by lazy { flat(MOBILE) }
    private val models: String by lazy { flat(MODELS) }
    private val layout: String by lazy { flat(LAYOUT) }

    @Test
    fun `the split is one shared rule with two values`() {
        assertTrue(
            "the two tables are named once, where the layout rules live, so the " +
                "model and both bodies read the same pair",
            layout.contains("enum class StandingsSplit { CONFERENCE, DIVISION }")
        )
    }

    @Test
    fun `only the four leagues that publish divisions offer the switch`() {
        assertTrue(
            "the flag is part of the catalog, beside hasStandings",
            models.contains("val hasDivisions: Boolean = false,")
        )
        assertEquals(
            "the NFL, NBA, MLB and the NHL are exactly the four that set it - every " +
                "other table (college, soccer, the WNBA, TheSportsDB) publishes one table only",
            4,
            Regex("hasDivisions = true").findAll(models).count()
        )
        assertTrue(
            "the NFL carries both flags, which is the shape the switch needs",
            models.contains(
                "SportsLeague( \"football/nfl\", \"NFL\", SportsKind.HEAD_TO_HEAD, " +
                    "hasStandings = true, hasDivisions = true )"
            )
        )
    }

    @Test
    fun `a division read asks ESPN for level 3`() {
        assertTrue(
            "the request carries the parameter ESPN reads the divisions by",
            repository.contains("level = if (divisions) DIVISION_LEVEL else null")
        )
        assertTrue(
            "and it is appended to the same standings query the conference table uses",
            repository.contains("(level?.let { \"&level=\$it\" } ?: \"\")")
        )
        assertTrue(
            "ESPN's division depth is 3, named once",
            repository.contains("private const val DIVISION_LEVEL = \"3\"")
        )
    }

    @Test
    fun `the two documents are cached and blamed apart`() {
        // A division table is a different document, not a view of the conference
        // one: sharing a cache slot would draw the wrong table for six hours, and
        // sharing a failure flag would paint an error over a table that answered.
        assertTrue(
            "one key per document",
            repository.contains("val key = tableKey(leaguePath, divisions)")
        )
        assertTrue(
            "the division key is the league path plus its own suffix",
            repository.contains("leaguePath + DIVISION_KEY_SUFFIX")
        )
        assertTrue(
            "the read and its write both go through the key",
            repository.contains("tableCache[key] = Cached(now, table)") &&
                repository.contains("tableCache[key]")
        )
        assertTrue(
            "and the failure is remembered under the same key",
            repository.contains("tableFailed += key") &&
                repository.contains("tableKey(leaguePath, divisions) in tableFailed")
        )
        assertTrue(
            "the college table's second window is the conference document's alone - " +
                "a division read must not merge the FCS half into it",
            repository.contains("leaguePath == COLLEGE_FOOTBALL && !divisions")
        )
    }

    @Test
    fun `the view model holds the two tables apart`() {
        assertTrue(
            "the split is state of its own, defaulting to the conference table",
            model.contains("private val _standingsSplit = MutableStateFlow(StandingsSplit.CONFERENCE)")
        )
        assertTrue(
            "the division table, its loading set and its failure set are the conference " +
                "ones' twins, not the same maps",
            model.contains("private val _divisionStandings = MutableStateFlow<Map<String, List<StandingGroup>>>(emptyMap())") &&
                model.contains("private val _divisionStandingsLoading = MutableStateFlow<Set<String>>(emptySet())") &&
                model.contains("private val _divisionStandingsFailed = MutableStateFlow<Set<String>>(emptySet())")
        )
        assertTrue(
            "the switch refuses a division view where the league publishes none",
            model.contains(
                "if (split == StandingsSplit.DIVISION && !selectedLeagueHasDivisions()) return"
            )
        )
        assertTrue(
            "and the division read is the repository's divisions parameter, on the " +
                "league's own path",
            model.contains("espn.standings(path, divisions = true, force = force)")
        )
        assertTrue(
            "the failure is read from the division slot of the repository too",
            model.contains("espn.lastStandingsFetchFailed(path, divisions = true)")
        )
        assertTrue(
            "the division retry drops only the division table",
            model.contains(
                "fun retryDivisionStandings() { val path = _selectedLeaguePath.value ?: return " +
                    "_divisionStandings.value = _divisionStandings.value - path"
            )
        )
        assertTrue(
            "and a division table is ranked by the same rule as the conference one, " +
                "so the NHL reads it on points",
            model.contains(
                "_divisionStandings.value = _divisionStandings.value + (path to divisions)"
            ) &&
                model.contains(
                    "val table = SportsStandingsOrder.sortedGroups( groups = groups, " +
                        "pointsTable = SportsLeagues.byPath(path)?.pointsTable == true )"
                )
        )
        assertTrue(
            "the division document names no conference, so the held conference table " +
                "lends it one - eight divisions are two conferences, not eight",
            model.contains(
                "val divisions = SportsStandingsLayout.withConferences( " +
                    "divisions = table, conferences = _standings.value[path].orEmpty() )"
            )
        )
    }

    @Test
    fun `both bodies draw the switch only where the league has divisions`() {
        assertTrue(
            "the TV body offers it above its table",
            hub.contains("private fun StandingsSplitToggle(") &&
                hub.contains("if (league.hasDivisions) {") &&
                hub.contains("StandingsSplitToggle(selected = split, onSelect = onSelectSplit)")
        )
        assertTrue(
            "the phone body offers the same pair of chips",
            mobile.contains("private fun StandingsSplitToggleMobile(") &&
                mobile.contains("if (league.hasDivisions) {") &&
                mobile.contains("StandingsSplitToggleMobile(selected = split, onSelect = onSelectSplit)")
        )
        assertTrue(
            "and both read their labels from the same two values",
            hub.contains("StandingsSplit.CONFERENCE to \"CONFERENCE\",") &&
                hub.contains("StandingsSplit.DIVISION to \"DIVISION\"") &&
                mobile.contains("StandingsSplit.CONFERENCE to \"CONFERENCE\",") &&
                mobile.contains("StandingsSplit.DIVISION to \"DIVISION\"")
        )
    }

    @Test
    fun `the switch outlives the table's status states`() {
        assertTrue(
            "each status state draws the switch above itself, so a division read that " +
                "is slow, failed or empty still shows the way back to the conference table",
            hub.contains("private fun StandingsSplitStatus(") &&
                hub.contains("groups == null && loading -> StandingsSplitStatus(") &&
                hub.contains("groups == null && failed -> StandingsSplitStatus(") &&
                hub.contains("groups.isNullOrEmpty() -> StandingsSplitStatus(")
        )
        assertTrue(
            "and the phone draws the same switch over the same three states",
            mobile.contains("private fun StandingsSplitStatusMobile(") &&
                mobile.contains("groups == null && loading -> StandingsSplitStatusMobile(") &&
                mobile.contains("groups == null && failed -> StandingsSplitStatusMobile(") &&
                mobile.contains("groups.isNullOrEmpty() -> StandingsSplitStatusMobile(")
        )
    }

    @Test
    fun `the screen hands the body the document the switch names`() {
        assertTrue(
            "the TV body reads the division table exactly when the switch says so and " +
                "the league publishes one",
            hub.contains(
                "val inDivisions = standingsSplit == StandingsSplit.DIVISION && " +
                    "standingsLeague.hasDivisions"
            ) &&
                hub.contains("(if (inDivisions) divisionStandings else standings)")
        )
        assertTrue(
            "with its own loading and failure pair, so a division wait never shows " +
                "the conference table's error",
            hub.contains(
                "(if (inDivisions) divisionStandingsLoading else standingsLoading)"
            ) &&
                hub.contains(
                    "(if (inDivisions) divisionStandingsFailed else standingsFailed)"
                )
        )
        assertTrue(
            "and the retry on that error state re-reads the document on screen",
            hub.contains("viewModel::retryDivisionStandings") &&
                mobile.contains("viewModel::retryDivisionStandings")
        )
        assertTrue(
            "the phone makes the same choice from the same state",
            mobile.contains(
                "val inDivisions = standingsSplit == StandingsSplit.DIVISION && " +
                    "standingsLeague.hasDivisions"
            ) &&
                mobile.contains("(if (inDivisions) divisionStandings else standings)")
        )
    }

    @Test
    fun `a switch is a new table, so it opens at its own top`() {
        assertTrue(
            "the TV column's scroll reset keys on the split as well as the league " +
                "and the conference",
            hub.contains("LaunchedEffect(leaguePath, conference, split) { listState.scrollToItem(0) }")
        )
        assertTrue(
            "the two-column body's states are keyed on the split too",
            hub.contains("key(league.path, split, index) {")
        )
        assertTrue(
            "and the conference a viewer had picked is dropped on a switch, so the " +
                "new table opens on ALL of itself",
            hub.contains(
                "var conference by remember(league.path, split) { mutableStateOf<String?>(null) }"
            ) &&
                mobile.contains(
                    "var conference by remember(league.path, split) { mutableStateOf<String?>(null) }"
                )
        )
        assertTrue(
            "the phone's list state is keyed the same way",
            mobile.contains("remember(league.path, conference, split)")
        )
    }

    @Test
    fun `a league change and a profile rebuild put the split back`() {
        assertEquals(
            "selecting a league and rebuilding the hub both return to the conference " +
                "table - a division choice belongs to the league it was made for, and " +
                "a rebuilt hub has no table at all",
            2,
            Regex("_standingsSplit\\.value = StandingsSplit\\.CONFERENCE")
                .findAll(model)
                .count()
        )
        assertTrue(
            "and a rebuilt hub drops the division tables it held",
            model.contains("_divisionStandings.value = emptyMap()") &&
                model.contains("_divisionStandingsLoading.value = emptySet()") &&
                model.contains("_divisionStandingsFailed.value = emptySet()")
        )
    }

    @Test
    fun `a league without divisions never asks for one`() {
        // The hasDivisions gate guards the fetch itself, so a soccer or college tab
        // cannot spend a request on a document that does not exist.
        assertTrue(
            "the fetch refuses any league without the flag",
            model.contains(
                "private fun ensureDivisionStandings(force: Boolean = false) { val path = _selectedLeaguePath.value " +
                    "?: return if (!selectedLeagueHasDivisions()) return"
            )
        )
    }

    private fun source(relative: String): String {
        val file = File(findSourceRoot(), relative)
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
        const val HUB = "com/kennyb1201/kbstream/ui/sports/SportsHubScreen.kt"
        const val VIEW_MODEL = "com/kennyb1201/kbstream/ui/sports/SportsHubViewModel.kt"
        const val REPOSITORY = "com/kennyb1201/kbstream/data/sports/EspnSportsRepository.kt"
        const val MOBILE = "com/kennyb1201/kbstream/ui/mobile/SportsHubScreenMobile.kt"
        const val MODELS = "com/kennyb1201/kbstream/data/sports/SportsModels.kt"
        const val LAYOUT = "com/kennyb1201/kbstream/ui/sports/SportsStandingsLayout.kt"
    }
}
