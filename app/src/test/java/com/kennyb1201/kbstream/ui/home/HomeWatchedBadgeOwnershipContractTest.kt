package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Home's two badge sets carry this profile's own state, unfiltered.
 *
 * Reported in the map's first life: "paw patrol has an eye marker on profil 1
 * but ive never watched it on this profile 1 only on the kids profile". The
 * rule then was that a title another profile positively owned draws no badge
 * here, however the marker resolved - and the checkmark was published straight
 * from the same preload cache, unfiltered, so the eye's fix left its twin.
 *
 * SUPERSEDED (spec 2026-12-01). Every leg behind the watched cache resolves per
 * ACTIVE profile now (Simkl and Trakt tokens in `<profileId>.…` stores, a
 * profile-scoped MDBList key, a BingeCat mapping resolved from the active
 * profile), and the cross-profile leak that actually bit was a fetch outliving
 * a profile switch - fixed by owner-stamping the CW snapshot. The filter
 * therefore had nothing left to withhold but this profile's own signed-in
 * badges, so both sets publish as they resolve, here and in the live collector.
 *
 * Read from the source: the resolution needs a device and two profiles.
 */
class HomeWatchedBadgeOwnershipContractTest {

    private val viewModel = normalized(stripComments(source(VIEW_MODEL)))

    @Test
    fun `the completed badge publishes exactly what the preload resolved`() {
        val refresh = viewModel.substringAfter("val markerMetas =")
            .substringBefore("Log.d(")
        assertTrue(
            "the completed set is published as resolved - no ownership filter, " +
                "no exemption set, nothing narrowed between the preload and the rail",
            refresh.contains("_watchedKeys.value = resolvedWatchedKeys")
        )
        assertFalse(
            "and no filter survives on the completed half",
            refresh.contains("filterNot") ||
                refresh.contains("keyOwnedByAnotherProfile") ||
                refresh.contains("explicitWatched")
        )
    }

    @Test
    fun `the eye still subtracts the completed set and nothing else`() {
        val eyePublish = viewModel.substringAfter("val markerMetas =")
            .substringAfter("_partialWatchedKeys.value =")
            .substringBefore("Log.d(")
        assertTrue(
            "the partial set still subtracts the completed one, so a row never " +
                "draws both badges",
            eyePublish.contains("resolvedPartialWatchedKeys - resolvedWatchedKeys")
        )
        assertFalse(
            "and it carries no ownership filter either",
            eyePublish.contains("filterNot") || eyePublish.contains("explicitWatched")
        )
    }

    @Test
    fun `a live watch write is applied as it arrived`() {
        val bus = viewModel.substringAfter("launchWatchStateUpdates(")
            .substringBefore("scheduleDynamicCatalogRefresh()")
        val completedPublish = bus.substringAfter("_watchedKeys.value =")
            .substringBefore("_partialWatchedKeys.value =")
        assertTrue(
            "the live update lands in the set directly",
            completedPublish.contains("current")
        )
        assertFalse(
            "with no sibling-ownership filter to strip it again",
            completedPublish.contains("keyOwnedByAnotherProfile") ||
                completedPublish.contains("explicitWatched")
        )
        assertTrue(
            "and the eye twin is applied the same way",
            bus.contains("_partialWatchedKeys.value = partial")
        )
    }

    @Test
    fun `the ownership bookkeeping Home used for badges is gone`() {
        listOf(
            "siblingOwnedMarkerIds",
            "siblingOwnedRailItemIds",
            "keyOwnedByAnotherProfile",
            "explicitWatchedKeys"
        ).forEach { term ->
            assertFalse(
                "Home must not carry $term any more - only the CW record half stays",
                viewModel.contains(term)
            )
        }
    }

    private fun source(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    val file = File(candidate, path)
                    assertTrue("source missing: $file", file.isFile)
                    return file.readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private fun stripComments(text: String): String =
        text.lineSequence()
            .joinToString("\n") { line ->
                val marker = line.indexOf("//")
                if (marker < 0) line else line.substring(0, marker)
            }

    private fun normalized(text: String): String = text.replace(Regex("\\s+"), " ").trim()

    private companion object {
        const val VIEW_MODEL = "com/kennyb1201/kbstream/ui/home/HomeViewModel.kt"
    }
}
