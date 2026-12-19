package com.kennyb1201.kbstream.data.tmdb

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch B: season posters come from the language-filtered TMDB season images list. */
class TmdbSeasonPosterTest {

    private fun poster(
        path: String,
        language: String?,
        votes: Double = 0.0,
        width: Int = 1000
    ) = TmdbImageAsset(
        filePath = path,
        iso6391 = language,
        voteAverage = votes,
        width = width
    )

    @Test
    fun `allowed season posters rank preferred then English then textless`() {
        val posters = listOf(
            poster("/fr.jpg", "fr", votes = 99.0),
            poster("/none.jpg", null, votes = 50.0),
            poster("/en.jpg", "en", votes = 20.0),
            poster("/es.jpg", "es", votes = 1.0)
        )
        assertEquals("/es.jpg", bestSeasonPosterPath(posters, "es-ES"))
        assertEquals("/en.jpg", bestSeasonPosterPath(posters, "ja-JP"))
        assertEquals("/en.jpg", bestSeasonPosterPath(posters, "en"))
        assertEquals(
            "/none.jpg",
            bestSeasonPosterPath(listOf(poster("/none.jpg", null), poster("/fr.jpg", "fr")))
        )
    }

    @Test
    fun `foreign season posters are dropped and votes then width break ties`() {
        assertNull("foreign-only list is an answered none", bestSeasonPosterPath(
            listOf(poster("/de.jpg", "de", votes = 10.0))
        ))
        assertNull(bestSeasonPosterPath(emptyList()))
        assertEquals(
            "/voted.jpg",
            bestSeasonPosterPath(
                listOf(
                    poster("/quiet.jpg", "en", votes = 2.0, width = 2000),
                    poster("/voted.jpg", "en", votes = 8.0, width = 500)
                )
            )
        )
        assertEquals(
            "/wide.jpg",
            bestSeasonPosterPath(
                listOf(
                    poster("/narrow.jpg", "en", votes = 5.0, width = 500),
                    poster("/wide.jpg", "en", votes = 5.0, width = 2000)
                )
            )
        )
    }

    @Test
    fun `memo key is partitioned by the profile language`() {
        assertEquals("42:2:en", seasonPosterMemoKey(42, 2, "en"))
        assertNotEquals(
            "a language switch must not serve the previous language's pick",
            seasonPosterMemoKey(42, 2, "en"),
            seasonPosterMemoKey(42, 2, "de_de")
        )
    }

    @Test
    fun `repository uses the season images endpoint and memoises an answered none`() {
        val api = source("com/kennyb1201/kbstream/data/tmdb/TmdbApiService.kt")
        assertTrue(api.contains("@GET(\"tv/{id}/season/{season_number}/images\")"))
        assertTrue(api.contains("suspend fun getSeasonImages("))
        assertTrue(api.contains("@Query(\"include_image_language\") imageLanguage: String = TmdbLanguage.imageLanguage()"))
        val seasonDetail = api.substringAfter("suspend fun getSeasonDetail(")
            .substringBefore("suspend fun getSeasonImages(")
        assertFalse(
            "episode reads must not pay for appended season images",
            seasonDetail.contains("append_to_response")
        )

        val repo = source("com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt")
        assertTrue(repo.contains("val key = seasonPosterMemoKey(id, number, TmdbLanguage.cacheTag())"))
        assertTrue(repo.contains("api.getSeasonImages(id, number, apiKey).posters"))
        assertTrue(repo.contains("bestSeasonPosterPath("))
        assertTrue(repo.contains("TmdbLanguage.currentLanguageTag()"))
        assertTrue(repo.contains("if (fetched.isFailure) return ArtAnswer(null, ArtSourceAnswer.UNANSWERED)"))
        assertTrue(
            "the null/none answer reaches the memo before the NONE return",
            repo.contains("seasonPosterMemo[key] = System.currentTimeMillis() to path\n        return if (path.isNullOrBlank())")
        )

        val models = source("com/kennyb1201/kbstream/data/tmdb/TmdbModels.kt")
        assertTrue(models.contains("@Json(name = \"poster_path\") val posterPath: String? = null"))
        assertFalse(
            "the season resolver no longer reads the primary poster_path",
            repo.substringAfter("suspend fun seasonPosterAnswer(")
                .substringBefore("private val SEASON_POSTER_TTL_MS")
                .contains("getSeasonDetail(id, number, apiKey).posterPath")
        )
    }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }
}
