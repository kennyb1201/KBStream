package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch B (Intro/outro/recap source and cache truth) contract pins. */
class IntroSkipBatchBContractTest {

    private val lookup = source("ui/player/IntroDbLookup.kt")
    private val helpers = source("ui/player/IntroDbHelpers.kt")
    private val rules = source("ui/player/IntroDbWideningRules.kt")
    private val chainRules = source("ui/player/IntroDbChainRules.kt")
    private val hub = source("com/kennyb1201/kbstream/data/anime/AnimeIdHub.kt")
    private val mpv = source("ui/player/MpvPlayerActivity.kt")
    private val native = source("ui/player/NativePlayerActivity.kt")
    private val gate = source("ui/player/PlayerKidsGate.kt")

    @Test
    fun `B1 failure classification drives full-answer cache writes`() {
        assertTrue(helpers.contains("val word = classifyIntroDbHttp(response?.code, response?.body != null)"))
        assertTrue(rules.contains("val fullAnswer: Boolean get() = legsAsked > 0 && legsAnswered == legsAsked"))
        assertTrue(rules.contains("internal fun classifyIntroDbHttp("))
        assertTrue(lookup.contains("introDbCacheWritable(identity, result.fullAnswer"))
        assertFalse(lookup.contains("if (!result.allLegsFailed)"))
    }

    @Test
    fun `B2 chain stops on Intro and one end kind with a per-leg timeout`() {
        val coreKinds = chainRules.substringAfter("internal val INTRO_DB_CORE_KINDS")
            .substringBefore("/**")
        assertTrue(chainRules.contains("val hasEnd = IntroDbMarkerType.Outro in present || IntroDbMarkerType.Credits in present"))
        assertTrue(chainRules.contains("return !(hasIntro && hasEnd)"))
        assertFalse(coreKinds.contains("Recap"))
        assertFalse(coreKinds.contains("Preview"))
        assertTrue(helpers.contains("internal const val INTRO_DB_LEG_TIMEOUT_MS = 4_000L"))
        assertTrue(helpers.contains("internal val introDbLegHttpClient"))
        assertTrue(helpers.contains("withTimeoutOrNull(INTRO_DB_LEG_TIMEOUT_MS)"))
    }

    @Test
    fun `B3 confidence precedence and SkipDB match weighting`() {
        assertTrue(chainRules.contains("internal fun introDbConfidenceRank("))
        assertTrue(chainRules.contains("introDbConfidenceRank(stamp) > introDbConfidenceRank(out[index])"))
        assertTrue(helpers.contains("skipDbConfidence(rowMatch, stamp.confidence)"))
        assertTrue(rules.contains("internal fun skipDbConfidence("))
    }

    @Test
    fun `B4 prefetch is duration-keyed and defers when unknown`() {
        assertTrue(lookup.contains("if (introDbDurationBucketMs(identity.durationMs) == null) return@withLock"))
        assertTrue(lookup.contains("coalescedChain(key, identity, showTitle, animeSkipClientId)"))
        assertTrue(mpv.contains("episodeTmdbRuntimeMs(targetSeason, targetEpisode)"))
        assertTrue(native.contains("nextEpisodeTmdbRuntimeMs(targetSeason, targetEpisode)"))
        assertTrue(mpv.contains("durationMs = runtimeMs"))
        assertTrue(native.contains("durationMs = runtimeMs"))
    }

    @Test
    fun `B5 canonical cache and suppression identity plus S0 guard`() {
        assertTrue(rules.contains("internal fun introDbCanonicalParentId("))
        assertTrue(rules.contains("parts += identity.language?.trim()"))
        assertTrue(rules.contains("parts += identity.profileKey?.trim()"))
        assertTrue(lookup.contains("profileKey = runCatching"))
        assertTrue(rules.contains("introDbCanonicalParentId(parentId)"))
        assertTrue(rules.contains("introDbCanonicalParentId(item.parentId) == parent"))
        assertTrue(hub.contains("if (season <= 0) return AnimeIdentity()"))
    }

    @Test
    fun `B6 identity edges and multi-episode composition`() {
        assertTrue(rules.contains("val hasPartialEpisode"))
        assertTrue(helpers.contains("if (isImdbId && !identity.hasPartialEpisode)"))
        assertTrue(chainRules.contains("if (season != 0)"))
        assertTrue(chainRules.contains("internal fun composeMultiEpisodeStamps("))
        assertTrue(rules.contains("internal fun uniqueAirDateIndex("))
        assertTrue(lookup.contains("uniqueAirDateIndex(defaults.map { it.airDate }"))
        assertTrue(mpv.contains("composeMultiEpisodeStamps(sets, runtimeMs)"))
        assertTrue(native.contains("composeMultiEpisodeStamps(sets, runtimeMs)"))
        assertTrue(helpers.contains("if (season == 0) return null"))
        assertTrue(source("ui/player/AutoSkipRules.kt").contains("fun isOfferableSegment"))
    }

    @Test
    fun `B7 MPV live guards and kids skip gate`() {
        val mpvEffective = mpv.substringAfter("private fun effectiveIntroStamps(): List<IntroDbStamp> {")
            .substringBefore("private fun endPanelTriggerMs")
        assertTrue(mpvEffective.contains("if (isLiveContent) return emptyList()"))
        assertTrue(mpv.contains("if (isLiveContent) {\n            introDbStamps = emptyList()"))
        assertTrue(native.contains("if (isLiveChannel) return emptyList()"))
        assertTrue(gate.contains("const val KEY_SKIP_SEGMENTS = \"playback.skip-segments\""))
        assertTrue(gate.contains("KEY_SKIP_SEGMENTS"))
        listOf(mpv, native).forEach { source ->
            assertTrue(source.contains("playerKidsGate.gate(this, PlayerKidsGateRules.KEY_SKIP_SEGMENTS)"))
        }
    }

    @Test
    fun `B8 concurrent lookups coalesce and 429 parks a leg`() {
        assertTrue(lookup.contains("private val inFlight = ConcurrentHashMap<String, CompletableDeferred<IntroDbChainResult>>()"))
        assertTrue(lookup.contains("if (inFlight.putIfAbsent(key, mine) != null) continue"))
        assertTrue(helpers.contains("private fun parkIntroDbLeg("))
        assertTrue(helpers.contains("if (response?.code == 429) parkIntroDbLeg(legName)"))
        assertTrue(helpers.contains("if (introDbLegParked(legName))"))
        assertTrue(helpers.contains("val legOutcomes = ArrayList<IntroDbLegRecord>(5)"))
        assertTrue(rules.contains("val legOutcomes: List<IntroDbLegRecord> = emptyList()"))
    }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val root = File(dir, "${prefix}src/main/java")
                if (root.isDirectory) {
                    val file = File(root, relative)
                    if (file.isFile) return file.readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }
}
