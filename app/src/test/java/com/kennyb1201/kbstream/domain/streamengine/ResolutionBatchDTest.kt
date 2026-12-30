package com.kennyb1201.kbstream.domain.streamengine

import com.kennyb1201.kbstream.data.addon.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch D5: 4320p/8K and dimension rows, and fail-closed unlabeled caps. */
class ResolutionBatchDTest {

    private fun s(title: String? = null, name: String? = null, description: String? = null) =
        Stream(name = name, title = title, description = description, url = "https://cdn.example.com/f.mkv")

    @Test
    fun `4320p, 8K and dimension labels rank above 4K`() {
        listOf(
            "Movie 4320p",
            "Movie 4320i HDR",
            "Movie 8K WEB-DL",
            "Movie 7680x4320",
            "Movie 7680 × 4320"
        ).forEach { title ->
            assertEquals(title, 6, StreamRanker.resolutionRank(s(title = title)))
        }
        assertEquals(6, StreamRanker.resolutionRankOf("MOVIE 8K"))
        assertEquals(6, StreamRanker.resolutionRankOf("7680x4320"))
        assertEquals(5, StreamRanker.resolutionRankOf("3840x2160"))
        assertEquals(4, StreamRanker.resolutionRankOf("2560x1440"))
        assertEquals(3, StreamRanker.resolutionRankOf("1920x1080"))
        assertEquals(2, StreamRanker.resolutionRankOf("1280x720"))
        assertEquals(1, StreamRanker.resolutionRankOf("854x480"))
        assertEquals("portrait dimensions use the short side", 3, StreamRanker.resolutionRankOf("1080x1920"))
        assertEquals(0, StreamRanker.resolutionRankOf("Movie WEB-DL"))
        assertEquals(0, StreamRanker.resolutionRank(s(title = "Movie WEB-DL")))
    }

    @Test
    fun `prose dimension labels rank too, but comparison prose does not`() {
        assertEquals(
            6,
            StreamRanker.resolutionRank(s(title = "Movie", description = "Available in 7680x4320"))
        )
        assertEquals(
            "also in 8K is a comparison, not this row's own quality",
            0,
            StreamRanker.resolutionRank(s(title = "Movie", description = "Also available in 8K"))
        )
        assertEquals(
            "a title's own 1080p is not raised by comparison prose",
            3,
            StreamRanker.resolutionRank(s(title = "Movie 1080p", description = "Also available in 8K"))
        )
    }

    @Test
    fun `8K is taller than every explicit cap`() {
        val eightK = s(title = "Movie 8K")
        assertFalse(AutoPlayQuality.atOrUnderCap(eightK, AutoPlayQuality.CAP_2160))
        assertFalse(AutoPlayQuality.atOrUnderCap(s(title = "Movie 4320p"), AutoPlayQuality.CAP_1080))
        assertNull(
            AutoPlayQuality.cappedPick(
                eightK,
                listOf(eightK),
                null,
                null,
                null,
                AutoPlayQuality.CAP_2160
            )
        )
    }

    @Test
    fun `unlabeled never ranks as cap-passing by default`() {
        val unlabeled = s(title = "Movie WEB-DL")
        assertFalse(AutoPlayQuality.atOrUnderCap(unlabeled, AutoPlayQuality.CAP_1080))
        assertTrue(
            "no ceiling still admits everything",
            AutoPlayQuality.atOrUnderCap(unlabeled, AutoPlayQuality.CAP_AUTO)
        )
        assertNull(
            AutoPlayQuality.cappedPick(
                unlabeled,
                listOf(s(title = "Movie 2160p"), unlabeled),
                null,
                null,
                null,
                AutoPlayQuality.CAP_1080
            )
        )
        assertTrue(AutoPlayQuality.atOrUnderCap(s(title = "Movie 1080p"), AutoPlayQuality.CAP_1080))
    }
}
