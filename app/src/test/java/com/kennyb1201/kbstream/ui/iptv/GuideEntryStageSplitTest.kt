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
            "a stage can be recorded",
            trace.contains("fun markStage(name: String, ms: Long)")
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
            "the wait before the read is timed too: compose -> the request going " +
                "out is where the grid builds its rows, and the 0.9.694 split left " +
                "it as the difference between the stages and the total",
            trace.contains("fun markRequestElapsed()") &&
                trace.contains("stages.append(\"request=\")") &&
                viewModel.contains("GuideEntryTrace.markRequestElapsed()")
        )
        assertTrue(
            "and it is a one-shot like the rest, so a scroll's request writes nothing",
            trace.contains("if (entryAtMs <= 0L || reported || requestRecorded) return")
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
                "of the process",
            repository.contains("if (guideChannels.isNotEmpty()) {") &&
                repository.contains(
                    "guideSnapshots[normalizedGuideUrl] = CachedGuideSnapshot(revision, snapshot)"
                )
        )
        assertTrue(
            "the warm is held back so the queue of startup IO gets the disk first",
            viewModel.contains("delay(GUIDE_SNAPSHOT_WARM_DELAY_MS)") &&
                viewModel.contains("const val GUIDE_SNAPSHOT_WARM_DELAY_MS = 12_000L")
        )
        assertTrue(
            "a pass in flight is left alone: a build that overlapped an import " +
                "could cache a half-imported table under the new revision",
            viewModel.contains("if (_isImportingGuide.value) return@launch")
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
