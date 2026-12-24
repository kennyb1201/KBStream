package com.kennyb1201.kbstream.ui.search

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Browse Keywords/Collections submenu says "Resolving …" only while a
 * resolve is really running (audit 2026-11-30, B2).
 *
 * The bug: the loading flag was `!hasEntries && !catalogResolveStarted`, and
 * `catalogResolveStarted` is the once-per-ViewModel latch that stays true after
 * the pass finishes - so in the one window where entries were owed but not yet
 * published (a tab re-select mid-resolve, or a profile switch on a cold cache)
 * the flag was forced false and the submenu said "Nothing to browse here yet.".
 *
 * The branches in the two composables were already right; only the flag fed to
 * them was wrong, so the pins below are about the flag's producers.
 */
class BrowseSubmenuResolvingContractTest {

    private val vm: String by lazy { flat(VIEW_MODEL) }

    // ── F1: an in-flight latch, apart from the once-per-session one ─────────

    @Test
    fun `a resolve in flight is tracked apart from a resolve ever started`() {
        assertTrue(
            "the two latches mean different things: one is the session guard, the " +
                "other is 'running right now'",
            vm.contains("private var catalogResolveStarted = false") &&
                vm.contains("private var catalogResolveInFlight = false")
        )
        assertTrue(
            "the pass sets both as it starts",
            vm.contains("catalogResolveStarted = true catalogResolveInFlight = true")
        )
        val finallyAt = vm.indexOf("resolveCatalogEntryPass() } finally {")
        assertTrue(
            "and runs inside a try whose finally clears the in-flight latch, so " +
                "EVERY exit does - the publish, the re-arm, an escaping exception",
            finallyAt >= 0 &&
                vm.indexOf("catalogResolveInFlight = false", finallyAt) > finallyAt
        )
        assertEquals(
            "one declaration and one clear: no other site can strand the latch on",
            2,
            Regex("catalogResolveInFlight = false").findAll(vm).count()
        )
    }

    @Test
    fun `the re-arm keeps its own meaning`() {
        assertTrue(
            "the once-per-session guard and its one re-arm are untouched (Browse L6): " +
                "only the in-flight latch is new",
            vm.contains("catalogResolveRearmed = true catalogResolveStarted = false")
        )
    }

    // ── F2: selecting the tab mid-resolve shows "Resolving …" ───────────────

    @Test
    fun `a select while a resolve is in flight keeps the resolving state`() {
        val block = slice(
            "fun selectBrowseCategory(",
            "/** A submenu entry press: open its dedicated discover screen. */"
        )

        assertTrue(
            "an in-flight resolve counts as resolving: its entries are owed, not absent",
            block.contains(
                "_browseSubmenuLoading.value = !hasEntries && " +
                    "(catalogResolveInFlight || willLaunch)"
            )
        )
        assertTrue(
            "and the about-to-launch case is the launch condition itself, evaluated " +
                "BEFORE the launch - a cold select has to be true in the same call, " +
                "because the coroutine has not set the latch yet",
            block.contains("val willLaunch = !catalogResolveStarted && !browseCacheFresh") &&
                block.contains("if (willLaunch) {")
        )
        assertFalse(
            "the old bare form is what forced the flag false mid-resolve",
            block.contains("!hasEntries && !catalogResolveStarted")
        )
        assertTrue(
            "chips already on screen are still never blanked: the has-entries term " +
                "is unchanged",
            block.contains("_browseSubmenuLoading.value = !hasEntries")
        )
    }

    @Test
    fun `a finished failed resolve still shows the honest empty state`() {
        val block = slice(
            "fun selectBrowseCategory(",
            "/** A submenu entry press: open its dedicated discover screen. */"
        )

        assertTrue(
            "the loading term reads ONLY the in-flight latch and the launch that is " +
                "about to happen - never `catalogResolveStarted`, which stays true " +
                "after a finished pass",
            block.contains(
                "_browseSubmenuLoading.value = !hasEntries && " +
                    "(catalogResolveInFlight || willLaunch)"
            ) && !block.contains("!hasEntries &&\n                (catalogResolveStarted")
        )
        assertTrue(
            "so a fully-failed pass (re-arm spent, nothing running) leaves both terms " +
                "false and the submenu says \"Nothing to browse here yet.\"",
            block.contains("val willLaunch = !catalogResolveStarted && !browseCacheFresh")
        )
    }

    // ── F3: the profile switch needs no label of its own ───────────────────

    @Test
    fun `a profile switch needs no resolving label, because it closes the submenu first`() {
        val block = slice(
            "private fun refreshKidsMode(",
            "private val _browseSubmenuLoading ="
        )
        val cleared = block.indexOf("_selectedBrowseCategoryKey.value =")
        val decided = block.indexOf("_browseSubmenuLoading.value = needsResolve")

        assertTrue("the refresh drops the open category", cleared >= 0)
        assertTrue("and only then decides the flag", decided >= 0)
        assertTrue(
            "the drop comes FIRST, so a still-running resolve has no open " +
                "Keywords/Collections submenu to mislabel here: the refresh cannot " +
                "strand the empty copy on a menu it has just closed. Opening one " +
                "again runs selectBrowseCategory, which reads the in-flight latch",
            cleared < decided
        )
        assertTrue(
            "and the resolve decision itself is unchanged",
            block.contains("val needsResolve = !catalogResolveStarted && !browseCacheFresh") &&
                block.contains("resolveCatalogEntries()")
        )
    }

    // ── F4: the publish still clears, in order ─────────────────────────────

    @Test
    fun `the pass publishes first and clears the flag second`() {
        val pass = slice(
            "private suspend fun resolveCatalogEntryPass() {",
            "/** * One name lookup with a single throttled-retry"
        )
        val publish = pass.indexOf("publishBrowseCategories(")
        val clear = pass.indexOf("_browseSubmenuLoading.value = false", publish)
        val rearm = pass.indexOf("catalogResolveStarted = false", clear)

        assertTrue("the publish is there", publish >= 0)
        assertTrue("the clear is there", clear >= 0)
        assertTrue(
            "publish first, clear second: clearing before the entries land would open " +
                "the empty label on a pass that is about to fill the menu",
            publish < clear
        )
        assertTrue(
            "and the one-re-arm reset stays AFTER the clear - a re-armed pass that " +
                "has not run yet must not leave the resolving label on",
            rearm > clear
        )
    }

    // ── the consumers are unchanged ────────────────────────────────────────

    @Test
    fun `both surfaces still branch on the one shared flag`() {
        assertTrue(
            "the TV's branch was correct: resolving only while there is nothing to render",
            flat(TV_BROWSER).contains(
                "submenuLoading && category.entries.isEmpty() ->"
            )
        )
        assertTrue(
            "and the phone's is the same branch on the same flag",
            flat(PHONE_SEARCH).contains(
                "browseSubmenuLoading && category.entries.isEmpty() ->"
            )
        )
    }

    // ── helpers ────────────────────────────────────────────────────────────

    private fun slice(from: String, to: String): String {
        val start = vm.indexOf(from)
        assertTrue("missing landmark: $from", start >= 0)
        val end = vm.indexOf(to, start)
        assertTrue("missing landmark after $from: $to", end > start)
        return vm.substring(start, end)
    }

    private fun flat(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText().replace(Regex("\\s+"), " ")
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
        const val VIEW_MODEL = "com/kennyb1201/kbstream/ui/search/SearchViewModel.kt"
        const val TV_BROWSER = "com/kennyb1201/kbstream/ui/search/BrowseBrowser.kt"
        const val PHONE_SEARCH = "com/kennyb1201/kbstream/ui/mobile/SearchScreenMobile.kt"
    }
}
