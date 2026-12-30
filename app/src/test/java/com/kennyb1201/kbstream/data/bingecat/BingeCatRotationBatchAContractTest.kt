package com.kennyb1201.kbstream.data.bingecat

import com.kennyb1201.kbstream.data.sync.BingeCatAuthRules
import com.kennyb1201.kbstream.data.sync.TrackerRefreshRules
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch A (spec 2026-12-29): port Trakt's bounded refused-refresh recovery and
 * sender-generation adoption to BingeCat.
 *
 * The field paste had a fresh refusal and a valid mapping, so the rules, the
 * bounded wait, the generation ordering, and the publish outcome all have to be
 * visible from one paste. These tests pin the pure decisions and the wiring
 * that makes them reach the repository.
 */
class BingeCatRotationBatchAContractTest {

    private val hour = 3_600_000L
    private val now = 1_000_000_000L

    private val repository by lazy {
        source("com/kennyb1201/kbstream/data/bingecat/BingeCatRepository.kt")
    }
    private val store by lazy {
        source("com/kennyb1201/kbstream/data/bingecat/BingeCatTokenStore.kt")
    }
    private val payload by lazy {
        source("com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt")
    }
    private val rules by lazy {
        source("com/kennyb1201/kbstream/data/sync/SyncRules.kt")
    }
    private val trace by lazy {
        source("com/kennyb1201/kbstream/data/sync/TrackerRefreshTrace.kt")
    }
    private val kitsu by lazy {
        source("com/kennyb1201/kbstream/data/kitsu/KitsuAuth.kt")
    }
    private val mal by lazy {
        source("com/kennyb1201/kbstream/data/mal/MalAuth.kt")
    }
    private val trakt by lazy {
        source("com/kennyb1201/kbstream/data/trakt/TraktRepository.kt")
    }
    private val simkl by lazy {
        source("com/kennyb1201/kbstream/data/simkl/SimklRepository.kt")
    }
    private val anilist by lazy {
        source("com/kennyb1201/kbstream/data/anime/AniListAuth.kt")
    }

    @Test
    fun `a two-device same-pair expiry recovers via the bounded wait and names waited-adopted`() {
        val loser = BingeCatToken(
            accessToken = "access-5",
            refreshToken = "refresh-5",
            expiresAtEpochMillis = now + hour,
            scope = "read",
            generation = 5L
        )
        // The sibling's publish has not landed yet: the old immediate re-read
        // saw no adoptable pair and latched needsReconnect.
        assertNull(
            BingeCatRefreshRecovery.adoptable(
                signedOut = false,
                held = loser,
                account = loser,
                refusedAccessToken = "access-5"
            )
        )

        // The bounded wait re-reads the account copy until gen 6 lands.
        val sibling = BingeCatToken(
            accessToken = "access-6",
            refreshToken = "refresh-6",
            expiresAtEpochMillis = now + hour,
            scope = "read",
            generation = 6L
        )
        val adopted = BingeCatRefreshRecovery.adoptable(
            signedOut = false,
            held = loser,
            account = sibling,
            refusedAccessToken = "access-5"
        )
        assertNotNull("the sibling's newer pair is adopted without a QR", adopted)
        assertTrue(
            "recovery waits for the account copy instead of latching on the first miss",
            repository.contains("private suspend fun awaitAdoptableAccountPair(refused: BingeCatToken)")
        )
        val wait = functionBody(repository, "private suspend fun awaitAdoptableAccountPair(")
        assertTrue(wait.contains("BINGECAT_REFRESH_RECOVERY_PULL_TIMEOUT_MS"))
        assertTrue(wait.contains("SupabaseSync.pullPrefsNow(app)"))
        assertTrue(wait.contains("while (attempt < BINGECAT_REFRESH_RECOVERY_ATTEMPTS)"))
        assertTrue(wait.contains("delay(BINGECAT_REFRESH_RECOVERY_WAIT_MS)"))
        assertTrue(wait.contains("account = store.readAccount()"))
        assertTrue(
            "the wait uses the same bound as Trakt Batch B",
            repository.contains("BINGECAT_REFRESH_RECOVERY_PULL_TIMEOUT_MS = 2_500L") &&
                repository.contains("BINGECAT_REFRESH_RECOVERY_WAIT_MS = 600L") &&
                repository.contains("BINGECAT_REFRESH_RECOVERY_ATTEMPTS = 5")
        )

        val retry = functionBody(repository, "private suspend fun retryWithAdoptedAccountPair(")
        assertTrue(retry.contains("awaitAdoptableAccountPair(refused)"))
        assertTrue(retry.contains("RECOVERY_WAITED_ADOPTED"))
        assertTrue(
            "a failed wait records waited-refused before the latch",
            functionBody(repository, "private fun refuseRecovery(")
                .contains("RECOVERY_WAITED_REFUSED")
        )
        assertTrue(
            "the refusal branch still retries exactly once with the adopted pair",
            count(repository, "service.refreshToken(") == 2
        )
        val recoveryCall = repository.indexOf("retryWithAdoptedAccountPair(refused = latest)")
        val refuseAfter = repository.indexOf("refuseSession()", recoveryCall)
        assertTrue("refuseSession is still after the recovery attempt", refuseAfter > recoveryCall)

        val line = TrackerRefreshRules.line(
            tracker = "bingecat",
            generation = 7L,
            adopted = true,
            outcome = TrackerRefreshRules.ADOPTED,
            generationBefore = 5L,
            recovery = TrackerRefreshRules.RECOVERY_WAITED_ADOPTED,
            publish = TrackerRefreshRules.PUBLISHED,
            publishGeneration = 7L
        )
        assertTrue(
            "the paste separates waited recovery from a refusal latch: $line",
            line.contains("recovery=waited-adopted") &&
                line.contains("genBefore=5 genAfter=7") &&
                line.contains("publish=published")
        )
        val refused = TrackerRefreshRules.line(
            tracker = "bingecat",
            generation = 5L,
            adopted = false,
            outcome = TrackerRefreshRules.REFUSED,
            generationBefore = 5L,
            recovery = TrackerRefreshRules.RECOVERY_WAITED_REFUSED,
            publish = TrackerRefreshRules.GATED,
            publishGeneration = 5L
        )
        assertTrue(refused.contains("recovery=waited-refused"))
    }

    @Test
    fun `sender generation adoption removes the max floor and keeps the live equal-gen pair`() {
        val apply = functionBody(payload, "private fun applyBingeCatAuth(")
        assertTrue(
            "the adopted pair keeps the sender's generation",
            apply.contains("val nextGeneration = generation") &&
                apply.contains("generation = nextGeneration")
        )
        assertFalse(
            "applyBingeCatAuth must not floor the sender's generation",
            apply.contains("maxOf(generation") ||
                apply.contains("maxOf(generation, local")
        )

        assertFalse(
            "an equal-generation different pair keeps the live local pair",
            BingeCatAuthRules.shouldAdopt(
                incomingAccess = "stale-echo",
                incomingExpiresAt = now + 30 * hour,
                incomingGeneration = 5L,
                localAccess = "live",
                localGeneration = 5L,
                nowMs = now
            )
        )
        assertTrue(
            "a newer sender generation is adopted",
            BingeCatAuthRules.shouldAdopt(
                incomingAccess = "winner",
                incomingExpiresAt = now + hour,
                incomingGeneration = 6L,
                localAccess = "loser",
                localGeneration = 5L,
                nowMs = now
            )
        )
        assertFalse(
            "an older generation is still refused",
            BingeCatAuthRules.shouldAdopt(
                incomingAccess = "echo",
                incomingExpiresAt = now + 30 * hour,
                incomingGeneration = 4L,
                localAccess = "live",
                localGeneration = 5L,
                nowMs = now
            )
        )
        assertFalse(
            "an older generation with the same access token cannot roll back local",
            BingeCatAuthRules.shouldAdopt(
                incomingAccess = "live",
                incomingExpiresAt = now + 30 * hour,
                incomingGeneration = 4L,
                localAccess = "live",
                localGeneration = 5L,
                nowMs = now
            )
        )
        assertTrue(rules.contains("Equal generation + different pair: keep the local pair"))
    }

    @Test
    fun `refresh mints account-aware generations and the sibling sweep has no local-only mint`() {
        assertEquals(
            "local and account both at 5 -> 6",
            6L,
            TrackerRefreshRules.nextGeneration(localGeneration = 5L, accountGeneration = 5L)
        )
        assertEquals(
            "a local copy ahead of the account does not collide with its own generation",
            7L,
            TrackerRefreshRules.nextGeneration(localGeneration = 6L, accountGeneration = 5L)
        )
        assertEquals(
            "an account copy ahead of local still moves forward",
            7L,
            TrackerRefreshRules.nextGeneration(localGeneration = 5L, accountGeneration = 6L)
        )

        val mints = count(repository, "generation = store.nextGeneration()")
        assertEquals(
            "connect and both refresh mints are account-aware",
            3,
            mints
        )
        assertFalse(
            "no refresh mint may use local-only +1",
            repository.contains("latest.generation + 1") ||
                repository.contains("account.generation + 1")
        )
        assertTrue(
            "the two refresh mints live in the normal refresh and the adopted retry",
            repository.substringAfter("private suspend fun retryWithAdoptedAccountPair(")
                .contains("generation = store.nextGeneration()")
        )

        // Sibling sweep, per service:
        // - Simkl: V2 tokens are device-local by design and never enter the sync
        //   payload (link state only), so there is no cross-device mint to order;
        //   V1 has no refresh token.
        // - AniList: issues no refresh token, so no rotation mint exists.
        // - Kitsu and MAL: connect and refresh already use accountGeneration.
        // - Trakt: connect and refresh already use store.nextGeneration().
        assertTrue(simkl.contains("so a V2 pair never enters the sync payload"))
        assertTrue(simkl.contains("publishLinkState()"))
        assertTrue(anilist.contains("NO REFRESH. AniList issues no refresh token"))
        assertTrue(
            "Kitsu connect is account-aware",
            kitsu.contains("store.save(token.copy(generation = store.nextGeneration()))")
        )
        assertTrue(
            "Kitsu refresh reads accountGeneration",
            kitsu.contains("accountGeneration = store.accountGeneration()")
        )
        assertTrue(
            "MAL connect is account-aware",
            mal.contains("store.save(token.copy(generation = store.nextGeneration()))")
        )
        assertTrue(
            "MAL refresh reads accountGeneration",
            mal.contains("accountGeneration = store.accountGeneration()")
        )
        assertTrue(
            "Trakt keeps the shared account-aware mint",
            trakt.contains("store.nextGeneration()")
        )
    }

    @Test
    fun `publish outcome and generation reach the refresh diagnostics line`() {
        val publishFn = functionBody(repository, "private fun publishAuthToSync()")
        assertTrue(publishFn.contains("TrackerRefreshRules.PUBLISHED"))
        assertTrue(publishFn.contains("TrackerRefreshRules.PUBLISH_FAILED"))
        assertTrue(publishFn.contains("BingeCatTrace.recordError(\"publish-failed\")"))
        assertTrue(publishFn.contains("declinedBingeCatPublish(appContext)"))
        assertTrue(publishFn.contains("clearPublishDeclined("))
        val declined = functionBody(repository, "private fun declinedBingeCatPublish(")
        assertTrue(declined.contains("recordPublishDeclined("))
        assertTrue(declined.contains("TrackerRefreshRules.GATED"))

        val recordStart = repository.indexOf("private fun recordRefreshOutcome(")
        val recordSig = repository.substring(recordStart).substringBefore('{')
        assertTrue(recordSig.contains("publish: String? = null"))
        assertTrue(recordSig.contains("publishGeneration: Long? = null"))
        val record = functionBody(repository, "private fun recordRefreshOutcome(")
        assertTrue(record.contains("publish = publish"))
        assertTrue(record.contains("publishGeneration = publishGeneration"))
        assertTrue(trace.contains("publish: String? = null"))
        assertTrue(trace.contains("publishGeneration: Long? = null"))

        val normal = functionBody(repository, "private suspend fun ensureFreshToken(")
        assertTrue(
            "a normal refresh records the publish result and its generation",
            normal.contains("val publish = if (saved)") &&
                normal.contains("publish = publish") &&
                normal.contains("publishGeneration = token.generation")
        )
        val retry = functionBody(repository, "private suspend fun retryWithAdoptedAccountPair(")
        assertTrue(
            "a recovered refresh records its publish result and generation",
            retry.contains("val publish = if (saved)") &&
                retry.contains("publish = publish") &&
                retry.contains("publishGeneration = token.generation")
        )

        val failed = TrackerRefreshRules.line(
            tracker = "bingecat",
            generation = 6L,
            adopted = false,
            outcome = TrackerRefreshRules.REFRESHED,
            publish = TrackerRefreshRules.PUBLISH_FAILED,
            publishGeneration = 6L
        )
        assertTrue(
            "one paste names publish-lost and the generation: $failed",
            failed.contains("publish=publish-failed") &&
                failed.contains("publishGen=6") &&
                failed.contains("gen=6")
        )
        val gated = TrackerRefreshRules.line(
            tracker = "bingecat",
            generation = 5L,
            adopted = false,
            outcome = TrackerRefreshRules.REFUSED,
            recovery = TrackerRefreshRules.RECOVERY_WAITED_REFUSED,
            publish = TrackerRefreshRules.GATED,
            publishGeneration = 5L
        )
        assertTrue(gated.contains("publish=gated"))
    }

    @Test
    fun `mapping survives recovery and pinned rails unhold after the heal`() {
        val wait = functionBody(repository, "private suspend fun awaitAdoptableAccountPair(")
        val retry = functionBody(repository, "private suspend fun retryWithAdoptedAccountPair(")
        val refuse = functionBody(repository, "private fun refuseRecovery(")
        val ensure = functionBody(repository, "private suspend fun ensureFreshToken(")
        listOf(wait, retry, refuse, ensure).forEach { body ->
            assertFalse("recovery never clears the mapping", body.contains("mapping.clear()"))
            assertFalse("recovery never signs the account out", body.contains("markSignedOut"))
        }
        assertTrue(
            "the mapping clear stays in explicit mapping/disconnect paths",
            repository.contains("pinnedMapping.clear()")
        )
        val sessionSave = functionBody(store, "fun save(token: BingeCatToken)")
        assertFalse("saving a recovered pair does not touch the mapping", sessionSave.contains("bingecat_map"))

        assertTrue(
            "the adopted retry bumps the pinned rail feed so Home reloads",
            retry.contains("PinnedRailFeed.bump()")
        )
        assertTrue(
            "adopting the account pair outside the retry also bumps the feed",
            functionBody(repository, "private fun adoptAccountPair()").contains("PinnedRailFeed.bump()")
        )
        assertTrue(
            "the read gate recovery bumps the feed too",
            functionBody(repository, "private suspend fun tokenOrRecoverRefusal()")
                .contains("PinnedRailFeed.bump()")
        )
    }

    private fun functionBody(source: String, signature: String): String {
        val start = source.indexOf(signature)
        assertTrue("missing $signature", start >= 0)
        val open = source.indexOf('{', start)
        assertTrue("missing body for $signature", open >= 0)
        var depth = 0
        var i = open
        while (i < source.length) {
            when (source[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return source.substring(open + 1, i)
                }
            }
            i++
        }
        error("unterminated body for $signature")
    }

    private fun count(haystack: String, needle: String): Int {
        var count = 0
        var index = haystack.indexOf(needle)
        while (index >= 0) {
            count++
            index = haystack.indexOf(needle, index + needle.length)
        }
        return count
    }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    val file = File(candidate, relative)
                    assertTrue("source missing: $file", file.isFile)
                    return file.readText()
                }
            }
            dir = dir.parentFile
        }
        error("source tree not found from ${System.getProperty("user.dir")}")
    }
}
