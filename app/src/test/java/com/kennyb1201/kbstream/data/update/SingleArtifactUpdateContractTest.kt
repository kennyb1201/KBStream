package com.kennyb1201.kbstream.data.update

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One artifact serves the phone and the TV, and the updater must never learn
 * which one it is running on.
 *
 * Phase 0 made the form factor a runtime fact (`FormFactor.isTv`) instead of a
 * build variant, because the app updates itself by downloading its own APK from
 * its release feed: a phone flavor and a TV flavor would mean two APKs, a feed
 * that has to choose between them, and an install that could cross-grade itself
 * into the wrong layout. This pins the consequence: no product flavors in the
 * build, and no form-factor branch in the update path.
 *
 * The one form-factor branch in `data/update` is `PlayUpdater`'s, and it does
 * not break this rule: that object is not this artifact's updater. It is the
 * store flow for the Play build, deliberately phone-only, and it never touches
 * the release feed or its APK. The pins below stay on [AppUpdater]. Its only
 * form-factor reads are the two cellular-saver exemptions: a television has no
 * phone data saver row, so the refusal must never fire there. The feed, the
 * download, and the install still answer the same way on every device.
 */
class SingleArtifactUpdateContractTest {

    private fun projectFile(relative: String): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("not found: $relative")
    }

    @Test
    fun `there is exactly one build variant per type`() {
        val gradle = projectFile("app/build.gradle.kts").readText()

        assertFalse(
            "a flavor split would fork the update feed",
            gradle.contains("productFlavors") || gradle.contains("flavorDimensions")
        )
    }

    @Test
    fun `the updater reads the form factor only for the TV cellular-saver exemption`() {
        val updater = File(
            projectFile("app/build.gradle.kts").parentFile,
            "src/main/java/com/kennyb1201/kbstream/data/update/AppUpdater.kt"
        ).readText()

        assertTrue(
            "the import is the shared runtime form factor",
            updater.contains("import com.kennyb1201.kbstream.FormFactor")
        )
        assertEquals(
            "only the two cellular-saver checks read isTv",
            2,
            Regex("FormFactor\\.isTv").findAll(updater).count()
        )
        val guard = "if (!FormFactor.isTv &&\n" +
            "            AppPreferences.getCellularDataSaver(context) &&\n" +
            "            NetworkMetering.isMetered(context)\n" +
            "        )"
        assertEquals(
            "both saver checks carry the TV exemption",
            2,
            Regex(Regex.escape(guard)).findAll(updater).count()
        )
    }

    @Test
    fun `the feed stays the published release's one apk and its metadata`() {
        val updater = File(
            projectFile("app/build.gradle.kts").parentFile,
            "src/main/java/com/kennyb1201/kbstream/data/update/AppUpdater.kt"
        ).readText()

        assertTrue(
            "the hash/version asset the release workflow publishes",
            updater.contains("\"metadata.json\"")
        )
        assertTrue(
            "and the APK is taken from the same release, not a form-factor name",
            updater.contains("endsWith(\".apk\")")
        )
    }
}
