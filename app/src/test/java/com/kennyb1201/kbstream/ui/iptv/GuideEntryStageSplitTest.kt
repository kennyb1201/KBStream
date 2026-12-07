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
