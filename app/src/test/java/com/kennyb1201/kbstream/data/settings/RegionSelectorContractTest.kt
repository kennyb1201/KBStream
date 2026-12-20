package com.kennyb1201.kbstream.data.settings

import com.kennyb1201.kbstream.data.tmdb.TmdbDetail
import com.kennyb1201.kbstream.data.tmdb.TmdbMovieReleaseDateEntry
import com.kennyb1201.kbstream.data.tmdb.TmdbMovieReleaseDates
import com.kennyb1201.kbstream.data.tmdb.TmdbMovieReleaseDatesResult
import com.kennyb1201.kbstream.data.tmdb.TmdbTvContentRating
import com.kennyb1201.kbstream.data.tmdb.TmdbTvContentRatings
import com.kennyb1201.kbstream.data.tmdb.certification
import com.kennyb1201.kbstream.data.tmdb.certificationUsOnly
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch E contract: Region defaults to US and stays independent of App language. */
class RegionSelectorContractTest {

    @Test
    fun defaultRegionIsUsAndNormalizesSafely() {
        assertEquals("US", AppRegion.DEFAULT)
        assertEquals("US", AppRegion.normalize(null))
        assertEquals("US", AppRegion.normalize(""))
        assertEquals("US", AppRegion.normalize("USA"))
        assertEquals("US", AppRegion.normalize("1!"))
        assertEquals("GB", AppRegion.normalize("gb"))
        assertEquals("ES", AppRegion.normalize(" es "))
        assertEquals("United States", AppRegion.label("US"))
        assertEquals("United Kingdom", AppRegion.label("gb"))
    }

    @Test
    fun regionPickerStartsWithUsAndHasUniqueCodes() {
        val options = AppRegion.OPTIONS
        assertTrue(options.size >= 20)
        assertEquals("US", options.first().code)
        assertEquals(options.size, options.map { it.code }.toSet().size)
        assertTrue(options.all { it.code.length == 2 && it.code == it.code.uppercase() })
        assertEquals(options.map { it.label to it.code }, AppRegion.pickerOptions())
    }

    @Test
    fun languageAndRegionAreSeparateSettings() {
        assertEquals("", AppLanguage.AUTO)
        assertEquals("US", AppRegion.DEFAULT)
        assertTrue(AppRegion.OPTIONS.none { it.label == "Español" })
        assertEquals("Español", AppLanguage.label("es"))
        assertEquals("Spanish", AppLanguage.englishName("es"))
    }

    @Test
    fun certificationReadsSelectedRegionAndKeepsUsDefault() {
        val detail = TmdbDetail(
            id = 1,
            releaseDates = TmdbMovieReleaseDates(
                results = listOf(
                    TmdbMovieReleaseDatesResult(
                        iso31661 = "US",
                        releaseDates = listOf(TmdbMovieReleaseDateEntry(certification = "PG-13"))
                    ),
                    TmdbMovieReleaseDatesResult(
                        iso31661 = "GB",
                        releaseDates = listOf(TmdbMovieReleaseDateEntry(certification = "12A"))
                    )
                )
            ),
            contentRatings = TmdbTvContentRatings(
                results = listOf(
                    TmdbTvContentRating(iso31661 = "US", rating = "TV-14"),
                    TmdbTvContentRating(iso31661 = "GB", rating = "15")
                )
            )
        )
        assertEquals("PG-13", detail.certificationUsOnly(isMovie = true))
        assertEquals("PG-13", detail.certificationUsOnly(isMovie = true, region = "US"))
        assertEquals("12A", detail.certificationUsOnly(isMovie = true, region = "GB"))
        assertEquals("12A", detail.certification(isMovie = true, region = "gb"))
        assertEquals("TV-14", detail.certificationUsOnly(isMovie = false))
        assertEquals("15", detail.certificationUsOnly(isMovie = false, region = "GB"))
    }
}
