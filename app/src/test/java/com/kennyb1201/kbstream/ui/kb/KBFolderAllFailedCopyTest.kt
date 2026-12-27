package com.kennyb1201.kbstream.ui.kb

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.kb.KBSourceOutcome
import com.kennyb1201.kbstream.data.kb.allKbSourcesFailed
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The KB folder's "no rails" copy, told apart from a real empty collection
 * (spec 2026-11-30, audit L4).
 *
 * Before the fix a folder whose every source failed reported "Nothing to show in
 * ... yet." - with a RETRY button attached to a message that did not suggest
 * retrying. The two rules below are the whole distinction: the loader's
 * all-failed summary, and the copy the ViewModel picks from it.
 */
@RunWith(RobolectricTestRunner::class)
class KBFolderAllFailedCopyTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    // ── the loader's summary ────────────────────────────────────────────

    @Test
    fun `every source failing is an all-failed folder`() {
        assertTrue(
            "two sources, both thrown: the folder is a load failure, not an " +
                "empty collection",
            allKbSourcesFailed(listOf(KBSourceOutcome.FAILED, KBSourceOutcome.FAILED))
        )
    }

    @Test
    fun `one answering source means the folder loaded`() {
        assertFalse(
            "partial failure is a folder with fewer rails, exactly as today - it " +
                "must not turn into an error and a RETRY nobody needs",
            allKbSourcesFailed(listOf(KBSourceOutcome.FAILED, KBSourceOutcome.LOADED))
        )
    }

    @Test
    fun `sources that answered empty are not a failure`() {
        assertFalse(
            "a TMDB list that legitimately contains nothing is an empty folder, " +
                "not an outage: nothing threw",
            allKbSourcesFailed(listOf(KBSourceOutcome.LOADED, KBSourceOutcome.LOADED))
        )
    }

    @Test
    fun `a folder with no sources is not a failure`() {
        assertFalse(
            "no sources is not 'every source failed' - there was nothing to fail",
            allKbSourcesFailed(emptyList())
        )
    }

    // ── the copy the ViewModel shows ────────────────────────────────────

    @Test
    fun `an all-failed folder says it could not load`() {
        assertEquals(
            "the same line the thrown route already used, so both routes mean " +
                "the same thing and no new copy is invented",
            context.getString(R.string.kb_folder_load_failed),
            kbFolderEmptyCopy("Sci-Fi", allSourcesFailed = true, context = context)
        )
    }

    @Test
    fun `an answered-empty folder keeps the empty copy`() {
        assertEquals(
            "no failure copy for a folder that answered nothing on a working " +
                "connection - that would be a false alarm",
            context.getString(R.string.kb_folder_empty_named, "Sci-Fi"),
            kbFolderEmptyCopy("Sci-Fi", allSourcesFailed = false, context = context)
        )
    }

    // ── the wiring, pinned in source ────────────────────────────────────

    @Test
    fun `the loader keeps the failure arm instead of collapsing it`() {
        val loader = source(LOADER)

        assertTrue(
            "a source that threw must stay distinguishable from one that " +
                "answered empty - the old collapse is where the distinction was lost",
            !loader.contains("}.getOrDefault(emptyList())") &&
                loader.contains("onFailure = { SourceAnswer.Failed }") &&
                loader.contains("answer is SourceAnswer.Failed") &&
                loader.contains("KBSourceOutcome.FAILED")
        )
        assertTrue(
            "and the folder's own summary is computed from those per-source " +
                "outcomes, not assumed",
            loader.contains("allSourcesFailed = allKbSourcesFailed(outcomes.filterNotNull())")
        )
    }

    @Test
    fun `the ViewModel asks the rule which copy to show`() {
        val vm = source(VIEW_MODEL)

        assertTrue(
            "an empty folder must not go straight to the empty-collection copy",
            vm.contains("kbFolderEmptyCopy(folder.title, loaded.allSourcesFailed, getApplication())")
        )
        assertTrue(
            "the copy itself now lives in the rule, so the two branches cannot " +
                "be re-inlined into the ViewModel",
            !vm.contains("Nothing to show in")
        )
    }

    // ── helpers ─────────────────────────────────────────────────────────

    private fun source(path: String): String {
        val file = File(findSourceRoot(), path)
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
        const val LOADER = "com/kennyb1201/kbstream/data/kb/KBContentLoader.kt"
        const val VIEW_MODEL = "com/kennyb1201/kbstream/ui/kb/KBFolderViewModel.kt"
    }
}
