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
 * Batch A store guarantees against real preferences: profile isolation across
 * interleaved locked writes, profile-blind locate/allRecords, and refusal of a
 * write that would drop a recoverable record from a damaged store.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = DownloadsBatchAStoreTest.NoopApplication::class)
class DownloadsBatchAStoreTest {

    class NoopApplication : Application()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val profileA = "batch-a-profile-a"
    private val profileB = "batch-a-profile-b"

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

    private fun record(id: String, profile: String, title: String = "Title $id") = DownloadRecord(
        id = id,
        key = "$profile|key-$id",
        profileId = profile,
        mediaKey = "media-$id",
        title = title,
        qualityLabel = "1080p",
        sourceUrl = "https://host.test/$id.mp4",
        state = DownloadState.DOWNLOADED,
        addedAt = 1L,
        updatedAt = 1L
    )

    @Test
    fun `interleaved profile writes keep each profile's records separate`() {
        assertTrue(DownloadsStore.putForProfile(context, profileA, record("a1", profileA)))
        assertTrue(DownloadsStore.putForProfile(context, profileB, record("b1", profileB)))

        // Interleave read-modify-writes as an active refresh/tick storm does.
        repeat(20) { tick ->
            assertTrue(
                DownloadsStore.mutateForProfile(context, profileA) { current ->
                    current.map { it.copy(updatedAt = 100L + tick) }
                }
            )
            assertTrue(
                DownloadsStore.mutateForProfile(context, profileB) { current ->
                    current.map { it.copy(updatedAt = 200L + tick) }
                }
            )
        }
        assertTrue(DownloadsStore.putForProfile(context, profileA, record("a2", profileA)))
        assertTrue(DownloadsStore.putForProfile(context, profileB, record("b2", profileB)))

        assertEquals(
            setOf("a1", "a2"),
            DownloadsStore.recordsForProfile(context, profileA).map { it.id }.toSet()
        )
        assertEquals(
            setOf("b1", "b2"),
            DownloadsStore.recordsForProfile(context, profileB).map { it.id }.toSet()
        )
        assertEquals(
            "a profile-blind lookup finds either profile without reading the active one",
            profileA,
            DownloadsStore.locate(context, "a1")?.profileId
        )
        assertEquals(profileB, DownloadsStore.locate(context, "b2")?.profileId)
        assertEquals(
            setOf("a1", "a2", "b1", "b2"),
            DownloadsStore.allRecords(context).map { it.id }.toSet()
        )
    }

    @Test
    fun `a refused write does not lose the record`() {
        val corrupt = "[{\"id\":\"kept\",\"key\":\"k\",\"mediaKey\":\"m\",\"title\":\"T\"," +
            "\"qualityLabel\":\"\",\"sourceUrl\":\"u\"},"
        store(profileA).edit()
            .putString(DownloadsStore.KEY_RECORDS_UNREADABLE, corrupt)
            .putString(DownloadsStore.KEY_RECORDS, corrupt)
            .commit()

        val written = DownloadsStore.putForProfile(
            context,
            profileA,
            record("other", profileA)
        )

        assertFalse("a write dropping the recoverable record is refused", written)
        assertEquals(
            listOf("kept"),
            DownloadsStore.recordsForProfile(context, profileA).map { it.id }
        )
        assertEquals(corrupt, store(profileA).getString(DownloadsStore.KEY_RECORDS, null))
        assertNull(
            "the refused write does not touch the other profile",
            DownloadsStore.locate(context, "other")
        )
        assertNull(store(profileB).getString(DownloadsStore.KEY_RECORDS, null))
    }
}
