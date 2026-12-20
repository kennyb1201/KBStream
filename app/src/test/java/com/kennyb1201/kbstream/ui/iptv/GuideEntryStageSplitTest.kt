package com.kennyb1201.kbstream.ui.iptv

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The guide's entry number has to be able to name its own bottleneck.
 *
 * `guide.entry=20222ms` (TCL, 0.9.692) arrived on a guide whose other numbers all
 * look healthy: the window read is capped at 80 channels, the program query is an
 * index seek, and the plans in the same paste report `explainMs=4`. So the paste
 * could say the guide takes twenty seconds and nothing about which part of it
 * does - and the four stages want opposite fixes. The snapshot is a full
 * source-channel load, the cached-match consult is a table read, the resolve pass
 * is the one that could move to import time, and the query is the one the plan
 * already clears.
 *
 * These pin the split, and the one entry-path allocation that was provably
 * avoidable: the display-name index. It is one entry per name variant of every
 * guide channel - tens of thousands of normalised strings on this source's
 * 15,893 - built on the first window read of every process, for a fuzzy path most
 * entries never reach. It is lazy now, so an entry that matches everything by id
 * never pays for it.
 *
 * Read from the sources: both are Android/Compose-adjacent classes this module
 * cannot instantiate.
 */
class GuideEntryStageSplitTest {

    private companion object {
        const val TRACE = "com/kennyb1201/kbstream/data/iptv/GuideEntryTrace.kt"
        const val REPOSITORY = "com/kennyb1201/kbstream/data/iptv/IptvRepository.kt"
        const val VIEWMODEL = "com/kennyb1201/kbstream/ui/iptv/IptvViewModel.kt"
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

    private val trace = source(TRACE)
    private val repository = source(REPOSITORY)
    private val viewModel = source(VIEWMODEL)

    @Test
    fun `the entry line names the stage that spent the time`() {
        assertTrue(
            "a stage can be recorded - and since 2026-12-10 it carries the chunk that " +
                "owns it, so a tail read cannot write the entry line",
            trace.contains("fun markStage(name: String, ms: Long, chunk: String = CHUNK_HEAD)")
        )
        assertTrue(
            "and it rides on the entry line, so COPY DIAGNOSTICS carries it",
            trace.contains("stages[\$stageText]")
        )
        assertTrue(
            "a scroll's window read must not pay for the split or write into a closed entry",
            trace.contains("if (entryAtMs <= 0L || reported) return")
        )
        assertTrue(
            "a new entry starts from an empty split",
            trace.contains("stages.setLength(0)")
        )
        listOf("snapshot", "matchCache", "resolve", "query").forEach { stage ->
            assertTrue(
                "the repository times the $stage stage",
                repository.contains("GuideEntryTrace.markStage(\"$stage\"")
            )
        }
        assertTrue(
            "the wait before the read is timed too: the 0.9.694 split left it as " +
                "the difference between the stages and the total",
            trace.contains("fun markRequestElapsed() = markElapsed(\"request\")") &&
                trace.contains("stages.append(name).append('=')") &&
                viewModel.contains("GuideEntryTrace.markRequestElapsed()")
        )
        assertTrue(
            "and it is a one-shot like the rest, so a scroll's request writes nothing",
            trace.contains("if (!marks.add(name)) return")
        )
    }

    /**
     * 2026-12-07, the 0.9.696 paste: `first-row=11175ms` with
     * `request=5135ms` - the stages now sum to the leg, so nothing leaks, and the
     * whole unexplained half sat in one mark. It could not be split because the
     * entry was stamped from a `LaunchedEffect`, which runs after the screen has
     * composed: composition was outside every figure, and the screen's effects
     * were inside `request`. These pin the three marks that bracket it.
     */
    @Test
    fun `the entry is bracketed into composition, the grid, effects and the read`() {
        val screen = source("com/kennyb1201/kbstream/ui/iptv/GuideScreen.kt")
        val grid = source("com/kennyb1201/kbstream/ui/iptv/GuideGridView.kt")
        assertTrue(
            "the clock starts in the BODY, where composition starts, or the row " +
                "build this week's fix touched is never measured",
            // The block returns a marker nobody reads: lint rejects a `remember`
            // whose body is Unit (RememberReturnType), and the effects that would
            // satisfy it run after the moment this mark exists to measure.
            screen.contains("remember {") &&
                screen.contains(
                    "com.kennyb1201.kbstream.data.iptv.GuideEntryTrace.markEntry()\n" +
                        "        true\n    }"
                )
        )
        assertTrue(
            "the screen's first effect stamps the end of composition",
            screen.contains("GuideEntryTrace.markComposeElapsed()")
        )
        assertTrue(
            "and the grid's body stamps the frame between the two",
            grid.contains("GuideEntryTrace.markGridElapsed()")
        )
        assertTrue(
            "the zap publication - a descriptor per channel per group - is timed " +
                "as its own span, because it is the largest thing in the effects gap",
            screen.contains("val zapAtMs = android.os.SystemClock.elapsedRealtime()") &&
                screen.contains("\"zap\",") &&
                screen.contains("android.os.SystemClock.elapsedRealtime() - zapAtMs")
        )
        assertTrue(
            "each mark writes once per entry, so a recomposition cannot double it",
            trace.contains("private val marks = HashSet<String>()") &&
                trace.contains("marks.clear()")
        )
    }

    @Test
    fun `the dump says what the snapshot warm did`() {
        assertTrue(
            "the `iptv:` line carries the warm's own figure, or the next paste " +
                "cannot tell 'never ran' from 'ran and lost'",
            repository.contains("\" warm=\$lastWarmNote\"") &&
                repository.contains("private var lastWarmNote = \"none\"")
        )
        assertTrue(
            "and it names a warm that left no snapshot behind",
            repository.contains("if (guideSnapshots.containsKey(normalizedGuideUrl)) \"\" else \"(lost)\"")
        )
    }

    @Test
    fun `the snapshot the entry used to build is built ahead of it`() {
        assertTrue(
            "the repository can build a snapshot without reading programs",
            repository.contains("suspend fun warmGuideSnapshot(epgUrl: String)") &&
                repository.contains("getOrCreateGuideSnapshot(normalizedGuideUrl)")
        )
        assertTrue(
            "an EMPTY snapshot is never memoized: a warm that loses the race with " +
                "the first import would otherwise leave the grid blank for the life " +
                "of the process - and a build that crossed an import is not held " +
                "under the old revision (spec 2026-12-10, F4)",
            repository.contains("if (guideChannels.isNotEmpty() && currentRevision == revision) {") &&
                repository.contains(
                    "guideSnapshots[normalizedGuideUrl] = CachedGuideSnapshot(revision, snapshot)"
                )
        )
        assertTrue(
            "D3: the warm begins at app start (Home/startup constructs the VM), not first entry",
            viewModel.contains("delay(GUIDE_SNAPSHOT_WARM_DELAY_MS)") &&
                viewModel.contains("const val GUIDE_SNAPSHOT_WARM_DELAY_MS = 0L")
        )
        assertTrue(
            "a pass in flight is WAITED OUT, not skipped: the warm runs once per " +
                "process, so an import open at 12 s used to make it a no-op and " +
                "every entry paid the snapshot (2026-12-09, F1)",
            viewModel.contains(
                "while (_isImportingGuide.value) delay(GUIDE_SNAPSHOT_IMPORT_WAIT_MS)"
            )
        )
        assertTrue(
            "and a pass that lands later re-warms, so the next entry finds a hit",
            viewModel.contains("if (wasImporting && !importing) {") &&
                viewModel.contains("warmAllEpgSnapshots()")
        )
        assertTrue(
            "a miss still says WHY for the warm diagnostics, and entry resolves via the alias index",
            repository.contains("warmMissReason(guideUrls") &&
                repository.contains("if (note == \"none\") return \"none\"") &&
                repository.contains("return if (held) \"stale\" else \"dropped\"") &&
                repository.contains("snapshot=skipped(alias-index)")
        )
        assertTrue(
            "and the closed line names the longest span rather than making the " +
                "reader subtract",
            trace.contains("top=\$topName=\${topMs}ms") &&
                trace.contains("private fun noteSpanLocked(name: String, ms: Long)")
        )
        assertTrue(
            "and it is wired to the ViewModel's construction, or it never runs",
            viewModel.contains("warmGuideSnapshots()")
        )
    }

    @Test
    fun `the display-name index is built only when a match needs it`() {
        assertTrue(
            "the index is lazy now",
            repository.contains(
                "val guideByDisplayName: Map<String, EpgChannelEntity> by lazy {"
            )
        )
        assertTrue(
            "and it is no longer a constructor argument, which is what made it eager",
            !repository.contains("val guideByDisplayName: Map<String, EpgChannelEntity>\n    )")
        )
        assertTrue(
            "the snapshot build only pays for the id index",
            repository.contains("val guideById = guideChannels.associateBy { normalizeLookupKey(it.id) }")
        )
    }
}
