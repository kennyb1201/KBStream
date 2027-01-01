package com.kennyb1201.kbstream.ui.detail

import com.kennyb1201.kbstream.data.tmdb.TmdbLanguage
import com.kennyb1201.kbstream.data.tmdb.TmdbReview
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Reviews language fence (Batch A): explicit review language, conservative
 * on-device detection, own-review exemption, G2 fallback preservation and
 * post-filter counts/copy wiring.
 */
class ReviewLanguageFenceTest {

    private val englishText =
        "This movie has a great story and the characters are very good."
    private val spanishText =
        "Esta película es muy buena y la historia tiene personajes interesantes."
    private val frenchText =
        "Ce film est très bon et les acteurs sont excellents dans cette histoire."
    private val germanText =
        "Dieser Film ist sehr gut und die Schauspieler sind wirklich gut."
    private val japaneseText = "この映画はとても良い作品で、演技も素晴らしいです。"

    @Test
    fun `English and Auto request en-US explicitly while non-English asks app language`() {
        assertEquals("en-US", TmdbLanguage.reviewLanguageFor(null))
        assertEquals("en-US", TmdbLanguage.reviewLanguageFor(""))
        assertEquals("en-US", TmdbLanguage.reviewLanguageFor("en"))
        assertEquals("en-US", TmdbLanguage.reviewLanguageFor("en-US"))
        assertEquals("es", TmdbLanguage.reviewLanguageFor("es"))
        assertEquals("de", TmdbLanguage.reviewLanguageFor("de"))
        assertEquals("zh-CN", TmdbLanguage.reviewLanguageFor("zh-Hans"))
    }

    @Test
    fun `conservative detector identifies clear text and keeps short text`() {
        assertEquals("en", ReviewLanguageRules.detectLanguage(englishText))
        assertEquals("es", ReviewLanguageRules.detectLanguage(spanishText))
        assertEquals("fr", ReviewLanguageRules.detectLanguage(frenchText))
        assertEquals("de", ReviewLanguageRules.detectLanguage(germanText))
        assertEquals("ja", ReviewLanguageRules.detectLanguage(japaneseText))
        assertNull(ReviewLanguageRules.detectLanguage("Muy buena"))
        assertNull(ReviewLanguageRules.detectLanguage("No la vi"))
        assertNull(ReviewLanguageRules.detectLanguage("OK"))
    }

    @Test
    fun `toggle on filters foreign rows but keeps own ambiguous and English`() {
        val english = review("tmdb:1", englishText)
        val spanish = review("trakt:2", spanishText)
        val shortForeign = review("trakt:3", "Muy buena")
        val ownForeign = review("trakt:4", spanishText, own = true)

        val filtered = ReviewLanguageRules.filterReviews(
            listOf(english, spanish, shortForeign, ownForeign),
            targetLanguage = "en",
            englishOnly = true
        )
        assertEquals(listOf("tmdb:1", "trakt:3", "trakt:4"), filtered.kept.map { it.id })
        assertEquals(1, filtered.filteredCount)
    }

    @Test
    fun `toggle off keeps all reviews and labels detected foreign language`() {
        val english = review("tmdb:1", englishText)
        val spanish = review("trakt:2", spanishText)
        val all = listOf(english, spanish)
        val unfiltered = ReviewLanguageRules.filterReviews(
            all,
            targetLanguage = "en",
            englishOnly = false
        )
        assertEquals(all, unfiltered.kept)
        assertEquals(0, unfiltered.filteredCount)

        assertNull(reviewForeignLanguageLabel(english))
        assertEquals(
            ReviewLanguageRules.displayName("es"),
            reviewForeignLanguageLabel(spanish)
        )
        assertNotNull(reviewForeignLanguageLabel(spanish))
    }

    @Test
    fun `non-English profile filters to its language but preserves G2 English fallback`() {
        val spanish = review("tmdb:1", spanishText)
        val english = review("trakt:2", englishText)
        val fallbackEnglish = review(
            "tmdb:3",
            englishText,
            language = "en",
            detectedLanguage = "en"
        )
        val short = review("trakt:4", "Muy buena")

        val filtered = ReviewLanguageRules.filterReviews(
            listOf(spanish, english, fallbackEnglish, short),
            targetLanguage = "es",
            englishOnly = true
        )
        assertEquals(
            listOf("tmdb:1", "tmdb:3", "trakt:4"),
            filtered.kept.map { it.id }
        )
        assertEquals(1, filtered.filteredCount)
        assertEquals(
            ReviewLanguageRules.displayName("en"),
            reviewForeignLanguageLabel(fallbackEnglish, targetLanguage = "es")
        )
    }

    @Test
    fun `wiring pins explicit request language cached by sent language and post-filter UI`() {
        val root = findSourceRoot()
        val api = read(root, "data/tmdb/TmdbApiService.kt")
        assertTrue(
            "detail bundled reviews request an explicit review language",
            api.contains("getMovie(") &&
                Regex(
                    "getMovie\\([\\s\\S]*?@Query\\(\\\"language\\\"\\) language: String\\? = TmdbLanguage\\.reviewLanguage\\(\\)"
                ).containsMatchIn(api) &&
                Regex(
                    "getTv\\([\\s\\S]*?@Query\\(\\\"language\\\"\\) language: String\\? = TmdbLanguage\\.reviewLanguage\\(\\)"
                ).containsMatchIn(api)
        )
        assertTrue(
            "both standalone review endpoints default to the explicit review language",
            Regex(
                "getMovieReviews\\([\\s\\S]*?@Query\\(\\\"language\\\"\\) language: String\\? = TmdbLanguage\\.reviewLanguage\\(\\)"
            ).containsMatchIn(api) &&
                Regex(
                    "getTvReviews\\([\\s\\S]*?@Query\\(\\\"language\\\"\\) language: String\\? = TmdbLanguage\\.reviewLanguage\\(\\)"
                ).containsMatchIn(api)
        )
        val repo = read(root, "data/tmdb/TmdbRepository.kt")
        assertTrue(
            "review cache keys are versioned and include the sent language",
            repo.contains("val key = \"reviews_v2:\$tmdbId:\$normalized:\$page:\$langTag\"") &&
                repo.contains("TmdbLanguage.reviewLanguage()") &&
                !repo.contains("val diskKey = \"reviews:\$key\"")
        )
        assertTrue(
            "detail cache rows are versioned and keyed by the sent review language",
            repo.contains("rlang=\${TmdbLanguage.reviewLanguageCacheTag()}") &&
                repo.contains("\"detail_v4:\$key\"")
        )
        val enrichment = read(root, "ui/detail/DetailRatingEnrichment.kt")
        assertFalse(
            "G2 fallback is app-language-only, not metadata-device-language driven",
            enrichment.contains("TmdbLanguage.metadataLanguage() != null")
        )
        assertTrue(
            "every enrichment page passes an explicit language",
            enrichment.contains("reviewLanguage != TmdbLanguage.ENGLISH_REVIEW_LANGUAGE") &&
                enrichment.contains("detectedLanguage = \"en\"")
        )
        val vm = read(root, "ui/detail/DetailViewModel.kt")
        val publishAt = vm.indexOf("private fun publishReviews()")
        val publish = vm.substring(
            publishAt,
            vm.indexOf("internal fun noteTraktReviewsEmpty", publishAt)
        )
        assertTrue(
            "publish filters both legs through the language fence",
            publish.contains("ReviewLanguageRules.filterReviews(") &&
                publish.contains("tmdbFilter.kept") &&
                publish.contains("traktFilter.kept") &&
                publish.contains("ReviewsTrace.noteLanguageFence(")
        )
        val trace = read(root, "data/reporting/ReviewsTrace.kt")
        assertTrue(
            "diagnostics include the language fence's filtered count",
            trace.contains("filtered=") && trace.contains("noteLanguageFence(")
        )
        val tv = read(root, "ui/detail/DetailScreen.kt")
        val phone = read(root, "ui/mobile/DetailScreenMobile.kt")
        listOf("DetailScreen.kt" to tv, "DetailScreenMobile.kt" to phone).forEach { (name, src) ->
            assertTrue(
                "$name counts painted post-filter cards",
                src.contains("val reviewPostFilterCount = rawReviews.size") &&
                    src.contains("R.string.reviews_showing_count") &&
                    src.contains("reviewPostFilterCount")
            )
            assertTrue(
                "$name names the toggle-off door in the filtered-empty state",
                src.contains("R.string.reviews_filtered_empty") &&
                    src.contains("reviewListPublished && reviewFilteredCount > 0")
            )
            assertTrue(
                "$name labels detected foreign reviews",
                src.contains("reviewForeignLanguageLabel(review)") &&
                    src.contains("R.string.reviews_language_foreign")
            )
        }
        val locales = listOf("values", "values-es", "values-de", "values-ja", "values-fr")
        val mainDir = root.parentFile.parentFile.parentFile.parentFile
        locales.forEach { locale ->
            val strings = File(mainDir, "res/$locale/strings.xml").readText()
            assertTrue("$locale has filtered-empty copy", strings.contains("reviews_filtered_empty"))
            assertTrue("$locale has foreign language label", strings.contains("reviews_language_foreign"))
        }
    }

    private fun review(
        id: String,
        content: String,
        own: Boolean = false,
        language: String? = null,
        detectedLanguage: String? = null
    ) = TmdbReview(
        id = id,
        author = "Author",
        content = content,
        own = own,
        language = language,
        detectedLanguage = detectedLanguage
    )

    private fun read(root: File, relative: String): String {
        val file = File(root, relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }
}
