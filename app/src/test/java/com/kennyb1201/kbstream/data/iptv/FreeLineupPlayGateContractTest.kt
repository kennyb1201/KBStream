package com.kennyb1201.kbstream.data.iptv

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Play build does not OFFER the built-in lineup.
 *
 * Decision recorded in `docs/play_listing.md` (2026-12-11): the listing tells
 * reviewers KBStream hosts nothing, so a one-press built-in directory of
 * third-party broadcaster streams must not exist in the build Play ships. The
 * sideload build keeps it.
 *
 * What the gate must not do is break a profile that already has the lineup, or
 * take the URL away: a viewer who types the same list is bring-your-own, which
 * is what every playlist is. Those are the pins below - a future edit that
 * gates `FreeLineup`'s own rules instead of the offer, or that "cleans up" an
 * existing install on a Play build, fails here.
 */
class FreeLineupPlayGateContractTest {

    private val policy by lazy { read("data/iptv/FreeLineup.kt") }
    private val viewModel by lazy { read("ui/iptv/IptvViewModel.kt") }
    private val tvGuide by lazy { read("ui/iptv/GuideScreen.kt") }
    private val mobileGuide by lazy { read("ui/mobile/GuideScreenMobile.kt") }
    private val tvHub by lazy { read("ui/sports/SportsHubScreen.kt") }
    private val mobileHub by lazy { read("ui/mobile/SportsHubScreenMobile.kt") }

    @Test
    fun `the gate is the Play build flag and nothing else`() {
        assertTrue(
            "the offer is allowed exactly where the build is not the Play build",
            policy.contains("val builtInOfferAllowed: Boolean get() = !BuildConfig.PLAY_BUILD")
        )
        assertEquals(
            "PLAY_BUILD must be read once, by the gate - a second reader is how a " +
                "build-dependent rule ends up half-applied",
            1,
            Regex("""BuildConfig\.PLAY_BUILD""").findAll(policy).count()
        )
    }

    @Test
    fun `every door to the offer is gated`() {
        val doors = mapOf(
            "the TV guide form" to tvGuide,
            "the phone guide form" to mobileGuide,
            "the TV sports hub" to tvHub,
            "the phone sports hub" to mobileHub
        )
        doors.forEach { (door, src) ->
            assertTrue(
                "$door must consult FreeLineup.builtInOfferAllowed before it draws the " +
                    "built-in offer",
                src.contains("FreeLineup.builtInOfferAllowed")
            )
        }
        // The two guide forms gate the offer branch itself; the two hubs keep a
        // retry card for an install the profile already carries, because that is
        // a repair rather than the offer.
        listOf(tvGuide, mobileGuide).forEach { src ->
            assertTrue(
                "a guide form gates the absent-lineup branch, not the installed one",
                src.contains("else if (") &&
                    src.contains("FreeLineup.builtInOfferAllowed) {")
            )
        }
        listOf(tvHub, mobileHub).forEach { src ->
            assertTrue(
                "a hub shows the card for an existing install, or where the offer is allowed",
                src.contains("if (freeInstalled || FreeLineup.builtInOfferAllowed) KBCard(")
            )
        }
    }

    @Test
    fun `the install has a backstop for any path the screens miss`() {
        val install = viewModel
            .substringAfter("fun installFreeLineup(")
            .substringBefore("var guideLineWritten")
        assertTrue(
            "an install reached on a build that cannot offer the lineup must return " +
                "before it writes any source",
            install.contains("if (!FreeLineup.builtInOfferAllowed) return")
        )
        assertTrue(
            "and the backstop comes before any work is started",
            install.indexOf("if (!FreeLineup.builtInOfferAllowed) return") <
                install.indexOf("installJob = viewModelScope.launch")
        )
    }

    @Test
    fun `an existing lineup is a user source, not something the gate removes`() {
        assertTrue(
            "the installed state still derives from the profile's own sources",
            viewModel.contains(".map { FreeLineup.isInstalled(it) }")
        )
        assertFalse(
            "the gate itself calls no removal - an upgrade to a Play build must " +
                "leave the profile's sources exactly as the viewer left them",
            policy.substringAfter("val builtInOfferAllowed: Boolean")
                .substringBefore("val installedLabel")
                .contains("remove")
        )
        assertTrue(
            "the label stops claiming \"built-in\" where the build cannot offer it",
            policy.contains(
                "val installedLabel: String get() = if (builtInOfferAllowed) " +
                    "INSTALLED_LABEL else IptvText.freeTvName()"
            )
        )
        listOf("the TV form" to tvGuide, "the phone form" to mobileGuide).forEach { (form, src) ->
            assertTrue(
                "$form shows the build-aware label",
                src.contains("FreeLineup.installedLabel")
            )
        }
    }

    @Test
    fun `the offer's rules still run for a lineup the viewer owns`() {
        // The lineup's own rules are pure string functions on the stored prefs:
        // the gate is about OFFERING it, never about what an installed URL does.
        listOf("fun isInstalled(", "fun install(", "fun remove(", "fun repairEpgEntry(")
            .forEach { rule ->
                assertTrue(
                    "FreeLineup must keep $rule independent of the build",
                    policy.contains(rule)
                )
            }
    }

    private fun read(relative: String): String {
        val file = File(findSourceRoot(), "com/kennyb1201/kbstream/$relative")
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }
}
