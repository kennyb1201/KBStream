package com.kennyb1201.kbstream.domain.streamengine

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.addon.StreamBehaviorHints
import com.kennyb1201.kbstream.data.settings.AppPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** SourcePicker Batch A: language defaults, binge fallback/tier promotion, keys. */
@RunWith(AndroidJUnit4::class)
class SourcePickerBatchARulesTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun toggles() {
        AppPreferences.setBingeGroupPrefer(context, true)
        AppPreferences.setBingeGroupReuse(context, true)
        AppPreferences.setBingeGroupFallback(context, true)
    }

    private fun row(title: String, url: String, addon: String, group: String? = null) = Stream(
        name = "$addon\n1080p",
        title = title,
        url = url,
        addonName = addon,
        behaviorHints = group?.let { StreamBehaviorHints(bingeGroup = it) }
    )

    @Test
    fun `fallback off still returns the full list but stops autoplay`() {
        AppPreferences.setBingeGroupFallback(context, false)
        val rows = listOf(
            row("Show S2E6 1080p WEB-DL", "https://a.example/1.mkv", "AIOStreams"),
            row("Show S2E6 1080p WEB-DL", "https://b.example/2.mkv", "FlixStreams")
        )
        val ordered = BingeGroupResolver.orderedForNextEpisode(
            context = context,
            streams = rows,
            previousBingeGroup = null,
            previousAddonName = "MissingAddon"
        )
        assertEquals(rows, ordered)
        assertFalse(
            BingeGroupResolver.autoplayMayStart(
                context = context,
                streams = rows,
                previousBingeGroup = null,
                previousAddonName = "MissingAddon"
            )
        )
    }

    @Test
    fun `promotion never crosses episode or language tiers`() {
        val wrongEpisode = row(
            "Show S2E5 1080p WEB-DL",
            "https://binge.example/wrong.mp4",
            "AIOStreams",
            "prov|1080p"
        )
        val correct = row("Show S2E6 1080p WEB-DL ENG", "https://good.example/right.mp4", "FlixStreams")
        val foreign = row(
            "Show S2E6 1080p WEB-DL RUS",
            "https://ru.example/ru.mp4",
            "AIOStreams",
            "prov|1080p"
        )
        val ordered = BingeGroupResolver.orderedForNextEpisode(
            context = context,
            streams = listOf(foreign, wrongEpisode, correct),
            previousBingeGroup = "prov|1080p",
            previousAddonName = "AIOStreams",
            episode = 2 to 6
        )
        assertEquals(correct, ordered.first())
        assertTrue(ordered.indexOf(wrongEpisode) > ordered.indexOf(correct))
        assertTrue(ordered.indexOf(foreign) > ordered.indexOf(correct))
    }

    @Test
    fun `structured keys keep the four collision shapes distinct`() {
        val addonA = StreamKey.addonIdentity("https://addon-a.example/manifest.json")
        val addonB = StreamKey.addonIdentity("https://addon-b.example/manifest.json")
        val hash = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        val keys = listOf(
            StreamKey.of(Stream(infoHash = hash, fileIdx = 0), addonA, 0),
            StreamKey.of(Stream(infoHash = hash, fileIdx = 1), addonA, 0),
            StreamKey.of(Stream(url = "https://same.example/f.mkv"), addonA, 0),
            StreamKey.of(Stream(url = "https://same.example/f.mkv"), addonB, 0),
            StreamKey.of(Stream(), addonA, 0),
            StreamKey.of(Stream(), addonA, 1)
        )
        assertEquals(6, keys.toSet().size)
    }
}
