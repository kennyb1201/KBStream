package com.kennyb1201.kbstream.ui.settings

import com.kennyb1201.kbstream.ui.components.PosterSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** E3 remainder: preview geometry stays landscape-correct and viewport-bounded. */
class PreviewLandscapeRemainderTest {

    @Test
    fun `landscape preview tile is 16 by 9 and scales from the large tile`() {
        val landscape = posterPreviewTileSize(
            posterWidthDp = PosterSize.MEDIUM.width.value,
            posterHeightDp = PosterSize.MEDIUM.height.value,
            landscape = true,
            availableHeightDp = 120f
        )
        assertEquals(16f / 9f, landscape.widthDp / landscape.heightDp, 0.001f)
        val portrait = posterPreviewTileSize(
            posterWidthDp = PosterSize.MEDIUM.width.value,
            posterHeightDp = PosterSize.MEDIUM.height.value,
            landscape = false,
            availableHeightDp = 120f
        )
        assertEquals(portrait.widthDp / portrait.heightDp, PosterSize.MEDIUM.width.value / PosterSize.MEDIUM.height.value, 0.001f)
        assertTrue("landscape is wider than the portrait tile", landscape.widthDp > portrait.widthDp)
        assertTrue("both fit the available height", landscape.heightDp <= 120f && portrait.heightDp <= 120f)
    }

    @Test
    fun `landscape phone preview frame is capped to the short viewport and TV stays full`() {
        assertEquals(160f, previewFrameHeightDp(isTv = false, screenHeightDp = 800), 0.001f)
        val landscapePhone = previewFrameHeightDp(isTv = false, screenHeightDp = 360)
        assertTrue("landscape phone frame shrinks", landscapePhone < 160f)
        assertTrue("but stays readable", landscapePhone >= 96f)
        assertEquals(200f, previewFrameHeightDp(isTv = true, screenHeightDp = 1080), 0.001f)
        assertEquals("floor protects tiny viewports", 96f, previewFrameHeightDp(isTv = false, screenHeightDp = 100), 0.001f)
        assertEquals("missing viewport falls back to the normal cap", 160f, previewFrameHeightDp(isTv = false, screenHeightDp = 0), 0.001f)
        assertEquals("negative viewport cannot shrink the frame", 160f, previewFrameHeightDp(isTv = false, screenHeightDp = -20), 0.001f)
    }

    @Test
    fun `small medium large landscape tiles remain ordered`() {
        val sizes = listOf(PosterSize.SMALL, PosterSize.MEDIUM, PosterSize.LARGE).map {
            posterPreviewTileSize(
                posterWidthDp = it.width.value,
                posterHeightDp = it.height.value,
                landscape = true,
                availableHeightDp = 140f
            )
        }
        assertEquals(sizes.sortedBy { it.heightDp }, sizes)
        assertTrue("sizes stay visibly distinct", sizes[0].heightDp < sizes[1].heightDp && sizes[1].heightDp < sizes[2].heightDp)
        sizes.forEach { tile ->
            assertEquals("every landscape tile keeps 16:9", 16f / 9f, tile.widthDp / tile.heightDp, 0.001f)
        }
        assertTrue("largest height is capped relative to the frame", sizes.last().heightDp <= 140f + 0.001f)
    }

    @Test
    fun `tiny preview bindings fall back to a safe positive tile`() {
        val tile = posterPreviewTileSize(
            posterWidthDp = PosterSize.LARGE.width.value,
            posterHeightDp = PosterSize.LARGE.height.value,
            landscape = true,
            availableHeightDp = 0f
        )
        assertTrue("tile never collapses to zero width", tile.widthDp > 0f)
        assertTrue("tile never collapses to zero height", tile.heightDp > 0f)
        assertEquals(16f / 9f, tile.widthDp / tile.heightDp, 0.001f)
    }
}
