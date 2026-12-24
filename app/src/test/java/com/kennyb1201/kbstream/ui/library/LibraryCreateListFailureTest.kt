package com.kennyb1201.kbstream.ui.library

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A local list-create that fails must complain, like a remote one does
 * (spec 2026-11-30, audit L6).
 *
 * `LocalLibraryStore.createList` returns null when the personal-lists blob will
 * not parse - it refuses to replace a file it could not read, which is correct -
 * but the ViewModel's local branch returned from the coroutine before the shared
 * failure message, so the field closed with no list and no message. The reorder
 * is the whole fix; these pins hold it in place.
 *
 * The remote branches and the success path are deliberately untouched: a local
 * list is still painted straight from the store's answer rather than waiting on
 * a confirmation refresh of the remote lists.
 */
class LibraryCreateListFailureTest {

    private val vm: String by lazy { source(VIEW_MODEL) }

    /** `createList`, from its declaration to `renameList`'s doc. */
    private fun createList(): String {
        val start = vm.indexOf("fun createList(source: LibrarySource, name: String) {")
        assertTrue("createList is missing", start >= 0)
        val end = vm.indexOf("/**\n     * Renames one list", start)
        assertTrue("the next mutator's doc is missing", end > start)
        return vm.substring(start, end)
    }

    @Test
    fun `a failed local create falls through to the shared message`() {
        val body = createList()

        assertTrue(
            "the early return must be gated on SUCCESS: an unconditional one is " +
                "what swallowed the failure message",
            body.contains(
                "if (created && source == LibrarySource.LOCAL_LIST) return@launch"
            )
        )
        assertTrue(
            "and the old unconditional form must be gone",
            !body.contains("if (source == LibrarySource.LOCAL_LIST) return@launch")
        )
        assertTrue(
            "the shared tail is still the one that speaks, through the localized message",
            body.contains("noteListAction(") &&
                body.contains("R.string.library_create_list_failed") &&
                body.contains("listSourceName(source)")
        )
    }

    @Test
    fun `the local branch does not carry its own copy of the message`() {
        assertEquals(
            "one message, reached by every branch: a second copy in the local null " +
                "arm would drift from the remote wording",
            1,
            Regex("R\\.string\\.library_create_list_failed").findAll(vm).count()
        )
    }

    @Test
    fun `the guard still precedes the remote confirmation refresh`() {
        val body = createList()
        val guard = body.indexOf("if (created && source == LibrarySource.LOCAL_LIST)")
        val refresh = body.indexOf("refreshListsOnly(selectCreated = source to trimmed)")

        assertTrue("the refresh is still there", refresh >= 0)
        assertTrue(
            "the local success must return BEFORE the refresh - refreshing the " +
                "remote lists to confirm a list this device already made is the " +
                "cost that guard exists to skip",
            guard in 0 until refresh
        )
    }

    @Test
    fun `the local success path is untouched`() {
        val body = createList()

        assertTrue(
            "the row is still appended from the store's own answer",
            body.contains("lists = _uiState.value.lists + local")
        )
        assertTrue(
            "and still selected immediately, with no toast on the way",
            body.contains("selectList(local)")
        )
        assertTrue(
            "the failure arm is the ONLY else the tail has, so success cannot " +
                "reach the complaint",
            body.contains(
                "if (created) {") && body.contains("} else {\n                noteListAction(")
        )
    }

    @Test
    fun `the message already names the local source`() {
        assertTrue(
            "LOCAL_LIST answers 'this device', so the shared copy reads " +
                "'Couldn't create \\\"<name>\\\" on this device.' with no new wording",
            vm.contains("LibrarySource.LOCAL_LIST ->") &&
                vm.contains("R.string.library_this_device")
        )
    }

    // ── helpers ─────────────────────────────────────────────────────────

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
        const val VIEW_MODEL = "com/kennyb1201/kbstream/ui/library/LibraryViewModel.kt"
    }
}
