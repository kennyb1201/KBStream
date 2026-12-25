package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * That an explicit Because-You-Watched press survives a recreated shell and
 * beats every stale recovery path.
 *
 * Source-pinned like [ActorHandoffWiringContractTest]: these are activity-result
 * callbacks and Compose effects, not things a plain JVM test can drive. The
 * pure resume matrix is asserted directly.
 */
class BywHandoffWiringContractTest {

    private val main: String by lazy { normalized(MAIN) }
    private val native: String by lazy { normalized(NATIVE) }
    private val mpv: String by lazy { normalized(MPV) }
    private val external: String by lazy { normalized(EXTERNAL) }

    @Test
    fun `all three players retire stale tickets and persist the BYW intent before finishing`() {
        listOf(
            "Native" to native,
            "MPV" to mpv,
            "External" to external
        ).forEach { (name, src) ->
            val body = src.substringAfter("private fun finishWithBywResult(")
            val clearNext = body.indexOf("NextEpisodeResult.clear(this)")
            val clearActor = body.indexOf("ActorHandoff.clear(this)")
            val persist = body.indexOf("BywHandoff.persist( this, BywHandoff.PendingByw(")
            val trace = body.indexOf("handoff: byw persisted action=\$action byw_id=\$imdbId")
            val result = body.indexOf("setResult(")
            val finish = if (result >= 0) body.indexOf("finish()", result) else -1

            assertTrue("$name must clear the stale next-episode ticket", clearNext >= 0)
            assertTrue("$name must clear any actor ticket", clearActor >= 0)
            assertTrue("$name must persist the BYW ticket", persist >= 0)
            assertTrue("$name must trace the persisted press", trace >= 0)
            assertTrue(
                "$name must persist before setResult and finish, because the callback may never run",
                persist < result && result < finish
            )
            assertTrue(
                "$name must retire stale tickets before finishing",
                clearNext < result && clearActor < result && clearNext < persist && clearActor < persist
            )
        }
    }

    @Test
    fun `the callback consumes the BYW ticket for a BYW action or lost extras and clears it otherwise`() {
        val callback = main.substring(
            main.indexOf("val playerResultLauncher"),
            main.indexOf("\"play_now\" ->")
        )
        assertTrue(
            "BYW actions and extras-lost exits both consult the persisted ticket",
            callback.contains(
                "val bywResultAction = resultAction == \"go_details\" || resultAction == \"play_now\""
            ) &&
                callback.contains(
                    "if (!countdownFired && (bywResultAction || resultAction == null))"
                ) &&
                callback.contains("BywHandoff.consumePersisted(context)") &&
                callback.contains("} else { BywHandoff.clear(context) null }")
        )
        assertTrue(
            "the callback traces the consumed ticket",
            callback.contains("\"handoff: byw consumed source=callback \"") &&
                callback.contains("action=\${bywPending.action} byw_id=\${bywPending.id}")
        )
        assertTrue(
            "the ticket identity feeds the same extras branches",
            callback.contains("putExtra(\"byw_id\", bywPending.id)") &&
                callback.contains("val action = data.getStringExtra(\"player_result_action\")")
        )
        assertTrue(
            "a BYW ticket owns the exit even when extras were lost",
            callback.contains(
                "val explicitExit = !countdownFired && " +
                    "(NextEpisodeHandoffRules.explicitActionOwnsExit(resultAction) || " +
                    "bywPending != null)"
            )
        )
    }

    @Test
    fun `an actor press clears a stale BYW ticket symmetrically`() {
        listOf("Native" to native, "MPV" to mpv).forEach { (name, src) ->
            val body = src.substringAfter("private fun navigateToActor(")
            val clearByw = body.indexOf("BywHandoff.clear(this)")
            val actorPersist = body.indexOf("ActorHandoff.persist( this, ActorHandoff.PendingActor(")
            assertTrue("$name must clear a stale BYW ticket on an actor tap", clearByw >= 0)
            assertTrue("$name must clear it before the actor result is built", clearByw < actorPersist)
        }
    }

    @Test
    fun `cold launch clears BYW on a deep link and retires or routes it before actor and next-episode`() {
        val cold = main.substring(main.indexOf("if (handledByExtras)"))
        val bywCold = cold.indexOf("BywHandoff.restoreIfDropped(context)")
        val actorCold = cold.indexOf("ActorHandoff.restoreIfDropped(context)")
        val nextCold = cold.indexOf("NextEpisodeResult.restoreIfDropped(context)")
        assertTrue("cold launch must restore a BYW ticket", bywCold >= 0)
        assertTrue(
            "BYW recovery runs before actor and next-episode recovery",
            bywCold < actorCold && actorCold < nextCold
        )
        val deepLink = cold
            .substringAfter("if (handledByExtras) {")
            .substringBefore("} else {")
        assertTrue("a launcher deep link must clear the BYW ticket", deepLink.contains("BywHandoff.clear(context)"))
        assertTrue(
            "the cold net traces picker retirement and the routed press",
            cold.contains("\"handoff: byw retired-picker source=cold\"") &&
                cold.contains("\"handoff: byw routed source=cold \"") &&
                cold.contains("action=\${pending.action} byw_id=\${pending.id}")
        )
    }

    @Test
    fun `the resume watchdog peeks BYW before deciding and never routes both tickets`() {
        val bywPeek = main.indexOf("val bywPeek = BywHandoff.peekPersisted(context)")
        val decision = main.indexOf("NextEpisodeHandoffRules.resumeRouteDecision(", bywPeek)
        assertTrue("the watchdog must peek BYW before the decision", bywPeek >= 0 && decision > bywPeek)
        assertTrue(
            "the pure matrix receives the BYW pending state",
            main.contains("pendingByw = bywPeek != null")
        )
        assertTrue(
            "the watchdog traces BYW retirement and routing",
            main.contains("\"handoff: byw retired-picker source=resume\"") &&
                main.contains("\"handoff: byw retired-deliberate-nav source=resume\"") &&
                main.contains("\"handoff: byw routed source=resume \"")
        )
        val route = main.substringAfter("NextEpisodeHandoffRules.ResumeRouteDecision.ROUTE -> {")
            .substringBefore("NextEpisodeHandoffRules.ResumeRouteDecision.RETIRE_PICKER -> {")
        assertTrue(
            "BYW owns the resume route and clears the next-episode ticket",
            route.contains("if (bywPeek != null) {") &&
                route.contains("NextEpisodeResult.clear(context)") &&
                route.indexOf("BywHandoff.restoreIfDropped(context)") <
                route.indexOf("NextEpisodeResult.restoreIfDropped(context)")
        )
        assertFalse(
            "a BYW route must not also launch the next-episode recovery",
            route.substringBefore("} else {").contains("routeRecoveredNextEpisodeHandoff")
        )
    }

    @Test
    fun `the resume matrix treats a pending BYW ticket like a persisted handoff`() {
        val matrix = listOf(
            Triple(
                "picker wins",
                NextEpisodeHandoffRules.resumeRouteDecision(
                    persistedHandoff = false,
                    profilePickerOnScreen = true,
                    pendingAutoPlaySet = false,
                    livePlayerSession = false,
                    deliberateDestination = false,
                    pendingByw = true
                ),
                NextEpisodeHandoffRules.ResumeRouteDecision.RETIRE_PICKER
            ),
            Triple(
                "live player skips",
                NextEpisodeHandoffRules.resumeRouteDecision(
                    persistedHandoff = false,
                    profilePickerOnScreen = false,
                    pendingAutoPlaySet = false,
                    livePlayerSession = true,
                    deliberateDestination = false,
                    pendingByw = true
                ),
                NextEpisodeHandoffRules.ResumeRouteDecision.SKIP_LIVE_PLAYER
            ),
            Triple(
                "pending autoplay skips",
                NextEpisodeHandoffRules.resumeRouteDecision(
                    persistedHandoff = false,
                    profilePickerOnScreen = false,
                    pendingAutoPlaySet = true,
                    livePlayerSession = false,
                    deliberateDestination = false,
                    pendingByw = true
                ),
                NextEpisodeHandoffRules.ResumeRouteDecision.SKIP_PENDING_AUTOPLAY
            ),
            Triple(
                "deliberate destination retires",
                NextEpisodeHandoffRules.resumeRouteDecision(
                    persistedHandoff = false,
                    profilePickerOnScreen = false,
                    pendingAutoPlaySet = false,
                    livePlayerSession = false,
                    deliberateDestination = true,
                    pendingByw = true
                ),
                NextEpisodeHandoffRules.ResumeRouteDecision.RETIRE_DELIBERATE_NAV
            ),
            Triple(
                "otherwise routes",
                NextEpisodeHandoffRules.resumeRouteDecision(
                    persistedHandoff = false,
                    profilePickerOnScreen = false,
                    pendingAutoPlaySet = false,
                    livePlayerSession = false,
                    deliberateDestination = false,
                    pendingByw = true
                ),
                NextEpisodeHandoffRules.ResumeRouteDecision.ROUTE
            ),
            Triple(
                "no ticket is none",
                NextEpisodeHandoffRules.resumeRouteDecision(
                    persistedHandoff = false,
                    profilePickerOnScreen = false,
                    pendingAutoPlaySet = false,
                    livePlayerSession = false,
                    deliberateDestination = false,
                    pendingByw = false
                ),
                NextEpisodeHandoffRules.ResumeRouteDecision.NONE
            )
        )
        matrix.forEach { (label, actual, expected) -> assertEquals(label, expected, actual) }
    }

    private fun normalized(relative: String): String =
        source(relative).replace(Regex("\\s+"), " ")

    private fun source(relative: String): String {
        val file = File(findSourceRoot(), relative)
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

    private companion object {
        const val MAIN = "com/kennyb1201/kbstream/MainActivity.kt"
        const val NATIVE = "com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt"
        const val MPV = "com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt"
        const val EXTERNAL = "com/kennyb1201/kbstream/ui/player/ExternalPlayerActivity.kt"
    }
}
