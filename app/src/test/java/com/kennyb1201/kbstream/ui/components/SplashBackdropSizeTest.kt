package com.kennyb1201.kbstream.ui.components

import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import org.junit.Assert.assertEquals
import org.junit.Test

/** F2: the pre-playback splash's decode box and TMDB rung by device memory tier. */
class SplashBackdropSizeTest {

    private val gb = 1024L * 1024L * 1024L

    @Test
    fun `a low-memory or unknown box uses the 1280x720 w1280 tier`() {
        listOf(0L, 1536L * 1024L * 1024L, 2L * gb).forEach { ram ->
            val spec = splashBackdropSize(ram)
            assertEquals("width for $ram", 1280, spec.width)
            assertEquals("height for $ram", 720, spec.height)
            assertEquals("rung for $ram", TmdbRepository.BACKDROP_BASE, spec.rungBase)
        }
    }

    @Test
    fun `a box above 2GB is capped at 1920x1080 from the original rung`() {
        val spec = splashBackdropSize(2L * gb + 1L)
        assertEquals(1920, spec.width)
        assertEquals(1080, spec.height)
        assertEquals(TmdbRepository.BACKDROP_BASE_FULL, spec.rungBase)
    }
}
