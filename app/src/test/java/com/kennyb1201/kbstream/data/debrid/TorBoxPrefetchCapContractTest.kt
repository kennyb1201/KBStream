package com.kennyb1201.kbstream.data.debrid

import com.kennyb1201.kbstream.data.addon.Stream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The prefetch warm is one concurrent wave, not the whole candidate list
 * (CW splash fix, Batch C).
 *
 * On a 1000-hash list the old warm issued ~4 waves of 100 at concurrency 3
 * inside a "15s" withTimeoutOrNull that cannot stop blocking OkHttp calls,
 * eating most of the 60-75s splash cap before the walk started. The cap is the
 * prefetch's own: the picker's badge pass still checks its full list.
 */
class TorBoxPrefetchCapContractTest {

    private val resolve by lazy {
        read("com/kennyb1201/kbstream/data/debrid/TorBoxResolve.kt")
    }
    private val client by lazy {
        read("com/kennyb1201/kbstream/data/debrid/TorBoxClient.kt")
    }
    private val main by lazy { read("com/kennyb1201/kbstream/MainActivity.kt") }

    private fun hash(index: Int): String = index.toString(16).padStart(40, '0')

    private fun row(index: Int): Stream =
        Stream(title = "row $index", infoHash = hash(index))

    @Test
    fun `the cap is one batch times the concurrency`() {
        assertEquals(100, TorBoxClient.BATCH_SIZE)
        assertEquals(3, TorBoxClient.BATCH_CONCURRENCY)
        assertEquals(
            TorBoxClient.BATCH_SIZE * TorBoxClient.BATCH_CONCURRENCY,
            TorBoxResolve.PREFETCH_WAVE_HASHES
        )
        assertEquals(300, TorBoxResolve.PREFETCH_WAVE_HASHES)
    }

    @Test
    fun `prefetch queries at most 300 hashes in candidate order`() {
        val rows = (0 until 1000).map(::row)
        val wave = TorBoxResolve.prefetchWave(rows)
        assertTrue("a longer list is marked capped", wave.capped)
        assertEquals("one wave is 300 hashes", 300, wave.hashes.size)
        assertEquals("head first", hash(0), wave.hashes.first())
        assertEquals("cut at the 300th candidate", hash(299), wave.hashes.last())
        assertFalse("the 301st hash stays unmemoized for the walk", hash(300) in wave.hashes)
    }

    @Test
    fun `candidate order survives dedup and non-hash rows`() {
        val rows = listOf(
            Stream(title = "direct", url = "https://cdn/example.mkv", infoHash = hash(999)),
            row(5),
            row(5),
            row(1),
            Stream(title = "no hash"),
            row(2),
            row(1)
        )
        val wave = TorBoxResolve.prefetchWave(rows)
        assertEquals(listOf(hash(5), hash(1), hash(2)), wave.hashes)
        assertFalse(wave.capped)
    }

    @Test
    fun `the boundary is inclusive at 300 and caps at 301`() {
        val exactly = TorBoxResolve.prefetchWave((0 until 300).map(::row))
        assertFalse(exactly.capped)
        assertEquals(300, exactly.hashes.size)

        val over = TorBoxResolve.prefetchWave((0 until 301).map(::row))
        assertTrue(over.capped)
        assertEquals(300, over.hashes.size)
        assertEquals(hash(299), over.hashes.last())
    }

    @Test
    fun `the prefetch uses the wave and leaves checkCached untouched`() {
        val body = resolve
            .substringAfter("suspend fun prefetchCached(")
            .substringBefore("/**\n     * The CDN link for one file of a cloud row")
        assertTrue("the prefetch takes the capped wave", body.contains("val hashes = prefetchWave(streams).hashes"))
        assertTrue(
            "size gate, answersAll skip, single check and fail-soft stay",
            body.contains("if (hashes.size < 2) return") &&
                body.contains("if (TorBoxClient.answersAll(hashes)) {") &&
                body.contains("TorBoxClient.checkCached(context, hashes)") &&
                body.contains("runCatchingCancellable {") &&
                body.contains("cached prefetch failed:")
        )
        assertTrue(
            "the badge pass's checkCached still chunks the whole list at BATCH_SIZE",
            client.contains("val batches = toQuery.chunked(BATCH_SIZE)") &&
                client.contains("Semaphore(BATCH_CONCURRENCY)")
        )
        assertFalse(
            "the cap belongs to the prefetch, not the client",
            client.contains("PREFETCH_WAVE_HASHES")
        )
    }

    @Test
    fun `stage trace splits order, prefetch and walk`() {
        val resolveDone = main.indexOf("handoff: resolve done rows=")
        val orderStage = main.indexOf("handoffStages.noteStage(pending, \"order\")")
        val prefetchStage = main.indexOf("handoffStages.noteStage(pending, \"prefetch\")")
        val prefetchTrace = main.indexOf("\"handoff: prefetch hashes=")
        val walkStage = main.indexOf("handoffStages.noteStage(pending, \"walk\")")
        val walkStart = main.indexOf("\"handoff: walk start candidates=")
        assertTrue(
            "order -> prefetch stage -> prefetch trace -> walk",
            resolveDone >= 0 &&
                resolveDone < orderStage &&
                orderStage < prefetchStage &&
                prefetchStage < prefetchTrace &&
                prefetchTrace < walkStage &&
                walkStage < walkStart
        )
        assertTrue(
            "the prefetch trace names count, capped and ms",
            main.contains(
                "\"handoff: prefetch hashes=\${prefetchWave.hashes.size} " +
                    "capped=\${prefetchWave.capped} ms=\$prefetchMs\""
            )
        )
        assertTrue(
            "the stage note sits before the bounded prefetch so a timeout names it",
            prefetchStage < main.indexOf("TorBoxResolve.prefetchCached(context, walkCandidates)")
        )
        assertTrue(
            "the existing 15s wrapper stays around the bounded warm",
            main.contains("withTimeoutOrNull(HANDOFF_PREFETCH_TIMEOUT_MS)") &&
                main.contains("private const val HANDOFF_PREFETCH_TIMEOUT_MS = 15_000L")
        )
    }

    private fun read(relative: String): String {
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
}
