package com.kennyb1201.kbstream.ui.streams

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.data.addon.Stream
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = SourcePickerShownSanitizerBehaviorTest.NoopApplication::class)
class SourcePickerShownSanitizerBehaviorTest {

    class NoopApplication : Application()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `details text removes shown URLs for adult and kids omits blocked addon`() {
        val stream = Stream(
            name = "1080p https://cdn.example/live/user/pass/1.ts?token=secret",
            title = "1080p Addon https://cdn.example/file.mkv",
            description = "Description https://cdn.example/desc?token=secret",
            url = "https://cdn.example/file"
        )
        val adult = SourceRowMenuRules.recordOf(
            stream = stream,
            addonLabel = "Provider https://addon.example/a?api_key=secret",
            isLiveChannel = false,
            kidsProfile = false
        )
        val adultText = SourceRowMenuRules.detailsText(adult, context)
        assertTrue(adultText, adultText.contains("1080p"))
        assertFalse(adultText, adultText.contains("http"))
        assertFalse(adultText, adultText.contains("cdn.example"))
        assertFalse(adultText, adultText.contains("addon.example"))
        assertFalse(adultText, adultText.contains("secret"))

        val kids = SourceRowMenuRules.recordOf(
            stream = stream,
            addonLabel = "Blocked https://addon.example/a?api_key=secret",
            isLiveChannel = false,
            kidsProfile = true
        )
        val kidsText = SourceRowMenuRules.detailsText(kids, context)
        assertFalse(kidsText, kidsText.contains("http"))
        assertFalse(kidsText, kidsText.contains("cdn.example"))
        assertFalse(kidsText, kidsText.contains("addon.example"))
        assertFalse(kidsText, kidsText.contains("secret"))
        assertFalse("blocked addon is omitted", kidsText.contains("Blocked"))
        assertFalse("blocked addon is omitted", kidsText.contains("Provider"))
    }
}
