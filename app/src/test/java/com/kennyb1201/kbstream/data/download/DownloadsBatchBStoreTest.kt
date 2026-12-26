package com.kennyb1201.kbstream.data.download

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Batch B store guarantees: per-profile cellular toggles stay separate, and the
 * captured cellular/rating policy fields round-trip in the owning profile only.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = DownloadsBatchBStoreTest.NoopApplication::class)
class DownloadsBatchBStoreTest {

    class NoopApplication : Application()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val profileA = "batch-b-profile-a"
    private val profileB = "batch-b-profile-b"

    private fun store(profileId: String) =
        Prefs.file(context, ProfileStorage.prefsName(profileId, DownloadsStore.PREFS_NAME))

    @Before
    fun setUp() {
        DownloadsStore.clearForProfile(context, profileA)
        DownloadsStore.clearForProfile(context, profileB)
        DownloadsStore.clearForProfile(context, null)
        store(profileA).edit().clear().commit()
        store(profileB).edit().clear().commit()
    }

    private fun record(
        id: String,
        profileId: String,
        allowCellular: Boolean = false,
        rating: String? = null,
        ratingChecked: Boolean = false
    ) = DownloadRecord(
        id = id,
        key = "$profileId|key-$id",
        profileId = profileId,
        mediaKey = "media-$id",
        title = "Title $id",
        qualityLabel = "1080p",
        sourceUrl = "https://host.test/$id.mp4",
        allowCellular = allowCellular,
        rating = rating,
        ratingChecked = ratingChecked,
        state = DownloadState.DOWNLOADED,
        addedAt = 1L,
        updatedAt = 1L
    )

    @Test
    fun `cellular toggle writes only its own profile`() {
        assertFalse(DownloadsStore.getDownloadOverCellularForProfile(context, profileA))
        assertFalse(DownloadsStore.getDownloadOverCellularForProfile(context, profileB))

        DownloadsStore.setDownloadOverCellularForProfile(context, profileA, true)

        assertTrue(DownloadsStore.getDownloadOverCellularForProfile(context, profileA))
        assertFalse(
            "the sibling profile's own switch does not move",
            DownloadsStore.getDownloadOverCellularForProfile(context, profileB)
        )
    }

    @Test
    fun `captured policy fields persist in the owning profile only`() {
        assertTrue(
            DownloadsStore.putForProfile(
                context,
                profileA,
                record("a1", profileA, allowCellular = true, rating = "G", ratingChecked = true)
            )
        )
        assertTrue(DownloadsStore.putForProfile(context, profileB, record("b1", profileB)))

        val storedA = DownloadsStore.recordsForProfile(context, profileA).single()
        assertTrue(storedA.allowCellular)
        assertEquals("G", storedA.rating)
        assertTrue(storedA.ratingChecked)

        val storedB = DownloadsStore.recordsForProfile(context, profileB).single()
        assertFalse(storedB.allowCellular)
        assertNull(storedB.rating)
        assertFalse(storedB.ratingChecked)

        DownloadsStore.mutateForProfile(context, profileA) { current ->
            current.map { it.copy(allowCellular = false, rating = "R") }
        }
        assertEquals("R", DownloadsStore.recordsForProfile(context, profileA).single().rating)
        assertNull(
            "the other profile's rating is untouched by a sibling mutation",
            DownloadsStore.recordsForProfile(context, profileB).single().rating
        )
    }
}
