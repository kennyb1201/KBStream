package com.kennyb1201.kbstream.data.tmdb

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The two kids-gate call sites read the US-only certification, and the display
 * path keeps its foreign fallback (spec 2026-11-30, F2/F3).
 *
 * [CertificationUsOnlyTest] executes the reads; this pins the wiring that a JVM
 * test cannot drive - the repository method the gate actually calls, the second
 * gate path through catalog metas (which used to read the display value
 * directly), and the trace that lands in a diagnostics paste.
 */
class KidsCertificationGateContractTest {

    @Test
    fun `both gate paths read the US-only certification`() {
        val repo = source(TMDB_REPO)

        val certification = repo.substringAfter("internal suspend fun usCertification(")
            .substringBefore("private fun gateCertification(")
        assertTrue(
            "usCertification must hand the resolved detail to the US-only gate helper, " +
                "not read the display value itself",
            certification.contains("gateCertification(\"tmdb:\$tmdbId\"") &&
                !certification.contains("certification(isMovie")
        )

        val gate = repo.substringAfter("private fun gateCertification(")
            .substringBefore("internal suspend fun kidsAllowed(")
        assertTrue(
            "the gate's read is certificationUsOnly",
            gate.contains("certificationUsOnly(isMovie = !isSeries, region = region)")
        )
        assertTrue(
            "and it is traced, so a paste can say what the ceiling saw",
            gate.contains("kidsCertGateLine(") && gate.contains("KidsCertTrace.record(line)")
        )

        val metas = repo.substringAfter("suspend fun kidsFilterMetas(")
            .substringBefore("suspend fun kidsFilterCollections(")
        assertTrue(
            "the catalog-meta gate goes through the same US-only helper - this is the " +
                "path the top-kids rails take",
            metas.contains("gateCertification(meta.id")
        )
        assertFalse(
            "it must not read the display certification, fallback and all",
            metas.contains("detail.certification(isMovie")
        )
    }

    @Test
    fun `the US-only read has no foreign fallback, and the display still does`() {
        val models = source(TMDB_MODELS)

        val gate = models.substringAfter("fun TmdbDetail.certificationUsOnly(")
            .substringBefore("fun TmdbDetail.certification(")
        assertFalse(
            "the gate must not flatten the array into the first available country",
            gate.contains("mapNotNull") || gate.contains("asSequence")
        )
        assertEquals(
            "one region lookup per branch - movie release_dates and series content_ratings",
            2,
            gate.split("it.iso31661.equals(country, ignoreCase = true)").size - 1
        )

        val display = models.substringAfter("fun TmdbDetail.certification(")
            .substringBefore("The release dates the two at-home decisions")
        assertTrue(
            "Detail keeps the fallback: a title with no US rating should still show " +
                "its foreign one on the meta row",
            display.contains("mapNotNull")
        )
    }

    @Test
    fun `every other ceiling decision reads US-only too`() {
        // The spec names the rails, but the rule it states is absolute: a
        // ceiling must never rest on a foreign rating. These three are ceiling
        // decisions of the same shape (KidsMode.allowed(ceiling, cert)), and a
        // fallback left on any of them leaves the same door open - a foreign
        // TV-Y would still let the profile open the Detail, weigh the title as
        // evidence, or receive its new-episode alert.
        val gates = mapOf(
            "the Detail gate" to
                "com/kennyb1201/kbstream/ui/detail/DetailViewModel.kt",
            "the new-episode alert" to
                "com/kennyb1201/kbstream/data/notifications/NewEpisodeChecker.kt",
            "the taste evidence" to
                "com/kennyb1201/kbstream/data/library/TasteProfile.kt"
        )
        gates.forEach { (what, path) ->
            val source = source(path)
            assertTrue(
                "$what must decide on certificationUsOnly",
                source.contains("certificationUsOnly(") &&
                    source.contains("region = ")
            )
        }
    }

    @Test
    fun `the gate's decisions reach the diagnostics paste`() {
        val diagnostics = source(DIAGNOSTICS)
        assertTrue(
            "the paste carries the kids.cert: lines",
            diagnostics.contains("KidsCertTrace.lines().forEach")
        )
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
        throw IllegalStateException("no src/main/java above ${System.getProperty("user.dir")}")
    }

    private companion object {
        const val TMDB_REPO = "com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt"
        const val TMDB_MODELS = "com/kennyb1201/kbstream/data/tmdb/TmdbModels.kt"
        const val DIAGNOSTICS = "com/kennyb1201/kbstream/data/reporting/Diagnostics.kt"
    }
}
