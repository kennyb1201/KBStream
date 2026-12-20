package com.kennyb1201.kbstream

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch Baseline remainders: refreshed profile + current cold journey generator. */
class BatchBaselineRemaindersContractTest {

    @Test
    fun `baseline profile has current classes and generator covers the cold journey`() {
        val root = findProjectRoot()
        val profile = File(root, "app/src/release/generated/baselineProfiles/baseline-prof.txt")
        val text = profile.readText()
        listOf(
            "DetailRatingsPhoneKt",
            "LaunchSplashKt",
            "HomePinnedSnapshot",
            "PinnedRailFeed"
        ).forEach { symbol -> assertTrue("baseline missing $symbol", text.contains(symbol)) }
        val startup = File(root, "app/src/release/generated/baselineProfiles/startup-prof.txt")
        assertTrue("startup profile missing", startup.isFile && startup.readText().contains("MainActivity"))
        val generator = File(
            root,
            "baselineprofile/src/main/java/com/kennyb1201/kbstream/baselineprofile/BaselineProfileGenerator.kt"
        ).readText()
        assertTrue(generator.contains("splashPickerHomeDetailPlayerJourney"))
        assertTrue(generator.contains("coldStartToHome()"))
        assertTrue(generator.contains("firstRailWalk()"))
        assertTrue(generator.contains("openDetailAndBack()"))
        val workflow = File(root, ".github/workflows/baseline-profile.yml").readText()
        assertTrue(workflow.contains("baseline-prof.txt") && workflow.contains("startup-prof.txt"))
    }

    private fun findProjectRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "app/src/main/AndroidManifest.xml").isFile) return dir
            dir = dir.parentFile
        }
        throw AssertionError("project root not found")
    }
}
