package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * BYW Details hijack fix: explicit player-result actions own their exit, and
 * the resume watchdog must not route a stale ticket over deliberate navigation.
 */
class NextEpisodeTicketOwnershipContractTest {

    private val main: String by lazy { source("com/kennyb1201/kbstream/MainActivity.kt") }

    private val rules: String by lazy {
        source("com/kennyb1201/kbstream/ui/player/NextEpisodeHandoffRules.kt")
    }

    @Test
    fun `explicit player actions own the exit and other results keep the ticket path`() {
        listOf("go_details", "play_now", "navigate_actor").forEach { action ->
            assertTrue(
                "\"$action\" is an explicit press and must retire the next-episode ticket",
                NextEpisodeHandoffRules.explicitActionOwnsExit(action)
            )
        }
        listOf(null, "", "next_episode", "unknown_action").forEach { action ->
            assertFalse(
                "\"$action\" must keep the persisted-ticket consultation path",
                NextEpisodeHandoffRules.explicitActionOwnsExit(action)
            )
        }
    }

    @Test
    fun `the callback retires an explicit action's ticket before consumePersisted can run`() {
        val callbackStart = main.indexOf("val playerResultLauncher")
        val callbackEnd = main.indexOf("\"play_now\" ->")
        assertTrue("player-result callback not found", callbackStart >= 0 && callbackEnd > callbackStart)
        val callback = main.substring(callbackStart, callbackEnd)

        val ruleCall = callback.indexOf(
            "NextEpisodeHandoffRules.explicitActionOwnsExit(resultAction)"
        )
        val clear = callback.indexOf("NextEpisodeResult.clear(context)")
        val consume = callback.indexOf("NextEpisodeResult.consumePersisted(context)")
        assertTrue("the callback must decide from the pure rule", ruleCall >= 0)
        assertTrue("the explicit arm must clear the ticket", clear >= 0)
        assertTrue("the consulted arm must still consume persisted tickets", consume >= 0)
        assertTrue(
            "the explicit-exit arm is decided before consumePersisted is reached",
            ruleCall < consume && clear < consume
        )
        assertTrue(
            "the explicit arm must be the branch guarding consumePersisted",
            callback.contains(
                "val nextConsumed = if (explicitExit) {"
            ) && callback.contains("} else {") &&
                callback.substringAfter("val nextConsumed = if (explicitExit) {")
                    .substringBefore("} else {")
                    .contains("NextEpisodeResult.clear(context)")
        )
        assertFalse(
            "the explicit arm must not consume the ticket it retired",
            callback.substringAfter("val nextConsumed = if (explicitExit) {")
                .substringBefore("} else {")
                .contains("consumePersisted")
        )
    }

    @Test
    fun `the callback traces explicit retirement and carries byw_id on entry`() {
        val callback = main.substring(
            main.indexOf("val playerResultLauncher"),
            main.indexOf("\"play_now\" ->")
        )
        assertTrue(
            "the retirement line names the action",
            callback.contains(
                "\"handoff: ticket retired-explicit-action \" +"
            ) && callback.contains("action=\${resultAction ?: \"none\"}")
        )
        assertTrue(
            "the entry line adds byw_id when the extra is present",
            callback.contains("val bywId = result.data?.getStringExtra(\"byw_id\")") &&
                callback.contains("(bywId?.let { \" byw_id=\$it\" } ?: \"\")")
        )
        assertTrue(
            "explicit exits emit retired-explicit, never a consumed memory/prefs claim",
            callback.contains("explicitExit -> \"retired-explicit\"") &&
                callback.contains("\"handoff: consumed source=\$consumedSource\"")
        )
        assertTrue(
            "the rule lives in NextEpisodeHandoffRules, not an inline string set",
            rules.contains("fun explicitActionOwnsExit(action: String?): Boolean = when (action)") &&
                rules.contains("\"go_details\", \"play_now\", \"navigate_actor\" -> true")
        )
    }

    @Test
    fun `resume watchdog retires a ticket on deliberate navigation after higher-priority guards`() {
        assertEquals(
            "no ticket is always NONE, even when resting on a deliberate destination",
            NextEpisodeHandoffRules.ResumeRouteDecision.NONE,
            NextEpisodeHandoffRules.resumeRouteDecision(
                persistedHandoff = false,
                profilePickerOnScreen = false,
                pendingAutoPlaySet = false,
                livePlayerSession = false,
                deliberateDestination = true
            )
        )
        assertEquals(
            "picker retirement still wins over deliberate navigation",
            NextEpisodeHandoffRules.ResumeRouteDecision.RETIRE_PICKER,
            NextEpisodeHandoffRules.resumeRouteDecision(
                persistedHandoff = true,
                profilePickerOnScreen = true,
                pendingAutoPlaySet = false,
                livePlayerSession = false,
                deliberateDestination = true
            )
        )
        assertEquals(
            "a live player still skips before deliberate navigation",
            NextEpisodeHandoffRules.ResumeRouteDecision.SKIP_LIVE_PLAYER,
            NextEpisodeHandoffRules.resumeRouteDecision(
                persistedHandoff = true,
                profilePickerOnScreen = false,
                pendingAutoPlaySet = false,
                livePlayerSession = true,
                deliberateDestination = true
            )
        )
        assertEquals(
            "pending autoplay still skips before deliberate navigation",
            NextEpisodeHandoffRules.ResumeRouteDecision.SKIP_PENDING_AUTOPLAY,
            NextEpisodeHandoffRules.resumeRouteDecision(
                persistedHandoff = true,
                profilePickerOnScreen = false,
                pendingAutoPlaySet = true,
                livePlayerSession = false,
                deliberateDestination = true
            )
        )
        assertEquals(
            "a deliberate destination retires the stale ticket instead of routing over it",
            NextEpisodeHandoffRules.ResumeRouteDecision.RETIRE_DELIBERATE_NAV,
            NextEpisodeHandoffRules.resumeRouteDecision(
                persistedHandoff = true,
                profilePickerOnScreen = false,
                pendingAutoPlaySet = false,
                livePlayerSession = false,
                deliberateDestination = true
            )
        )
        assertEquals(
            "without deliberate navigation the lost-callback recovery still routes",
            NextEpisodeHandoffRules.ResumeRouteDecision.ROUTE,
            NextEpisodeHandoffRules.resumeRouteDecision(
                persistedHandoff = true,
                profilePickerOnScreen = false,
                pendingAutoPlaySet = false,
                livePlayerSession = false,
                deliberateDestination = false
            )
        )
    }

    @Test
    fun `the resume observer computes deliberate destinations and retires them with a trace`() {
        assertTrue(
            "deliberate means anything the viewer navigated to, excluding Player, Home and ProfilePicker",
            main.contains(
                "deliberateDestination = screen !is Screen.Player && " +
                    "screen !is Screen.Home && screen !is Screen.ProfilePicker"
            )
        )
        val deliberateBranch = main.substringAfter(
            "NextEpisodeHandoffRules.ResumeRouteDecision.RETIRE_DELIBERATE_NAV -> {"
        ).substringBefore("NextEpisodeHandoffRules.ResumeRouteDecision.NONE -> Unit")
        assertTrue(
            "the deliberate decision clears both stores and traces retirement without routing",
            deliberateBranch.contains("NextEpisodeResult.clear(context)") &&
                deliberateBranch.contains(
                    "handoff: recovery retired-deliberate-nav source=resume"
                ) &&
                !deliberateBranch.contains("routeRecoveredNextEpisodeHandoff")
        )
        assertEquals(
            "only the resume watchdog gets the new input; cold launch is unchanged",
            1,
            Regex("deliberateDestination =").findAll(main).count()
        )
        assertEquals(
            "there is exactly one resume decision call site",
            1,
            Regex(Regex.escape("NextEpisodeHandoffRules.resumeRouteDecision("))
                .findAll(main).count()
        )
    }

    private fun source(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText().replace(Regex("\\s+"), " ")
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
