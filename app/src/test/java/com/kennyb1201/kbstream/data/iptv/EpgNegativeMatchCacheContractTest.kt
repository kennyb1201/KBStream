package com.kennyb1201.kbstream.data.iptv

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A channel with no guide match must not be re-matched on every lineup query.
 *
 * The positive cache is keyed by the source URL, so a "no source matched" answer
 * had nowhere to live and the whole name/callsign matcher re-ran for every
 * unmatched channel. These are the wiring pins for the separate guide-set key.
 */
class EpgNegativeMatchCacheContractTest {

    private val sourceRoot: File by lazy {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return@lazy candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private fun source(path: String): String = File(sourceRoot, path).readText()

    private val repository by lazy {
        source("com/kennyb1201/kbstream/data/iptv/IptvRepository.kt")
    }
    private val dao by lazy {
        source("com/kennyb1201/kbstream/data/iptv/IptvDao.kt")
    }

    @Test
    fun `a negative is stored under its own durable guide-set key, never a source URL`() {
        assertTrue(
            "F3 (2026-12-10): the key is built from the playlist and each source's " +
                "persisted import stamp, so it survives the process",
            repository.contains("GuideMatchKey.negative(") &&
                repository.contains("GuideImportStamp.of(appContext, url)")
        )
        assertTrue(
            "the playlist's own channel ids are part of it, so a reload invalidates it",
            repository.contains("playlistFingerprint = GuideMatchKey.playlistFingerprint(channelIds)")
        )
        assertTrue(
            "and the old per-process nonce is gone - it made every cold start re-resolve",
            !repository.contains("NEGATIVE_MATCH_NONCE")
        )
        assertTrue(
            "the stamp moves on a real import, which is the one thing that can make a " +
                "verdict wrong",
            repository.contains("GuideImportStamp.record(appContext, normalizedUrl)")
        )
        assertTrue(
            "the resolution pass writes the no-match row",
            repository.contains("epgUrl = negativeKey") &&
                repository.contains("matchType = EpgMatchType.NO_MATCH.name")
        )
        assertTrue(
            "and a cached negative is read as an answer, not as a positive source match",
            repository.contains("cachedNegative.containsKey(channel.id)")
        )
    }

    @Test
    fun `routine imports keep matches and negative stamps while pruning vanished channels`() {
        assertTrue(
            "promotion must not route through the match-deleting clear",
            dao.contains("clearGuideBySource(sourceUrl, keepMatches = true)")
        )
        assertTrue(
            "the full clear still deletes matches for source removal and staging cleanup",
            dao.contains("if (!keepMatches) deletePlaylistEpgMatchesByGuide(sourceUrl)")
        )
        assertTrue(
            "promotion prunes only matches whose guide channel vanished, inside the swap transaction",
            dao.contains("deletePlaylistEpgMatchesForMissingChannels(sourceUrl)") &&
                dao.contains("AND NOT EXISTS")
        )
        assertTrue(
            "the import stamp rotates only when the channel set changes materially",
            repository.contains("GuideMatchRetentionRules.isMaterialChannelSetChange(") &&
                repository.contains("GuideImportStamp.hasRecorded(appContext, normalizedUrl)")
        )
    }

    @Test
    fun `both lineup reads consult the negative cache`() {
        assertTrue(
            "the guide lineup, cached resolver, program window, entry prewarm and background fill all build the same key",
            repository.split("val negativeKey = GuideMatchKey.negative(").size - 1 == 5
        )
        assertTrue(
            "four resolver paths pass the loaded negative map in, and the cached guide lookup consults it directly",
            repository.split("cachedNegative = cachedNegative").size - 1 == 4 &&
                repository.contains("cachedNegative.containsKey(query.key)")
        )
    }

    @Test
    fun `stale guide-set rows are pruned without dropping the current answer`() {
        assertTrue(
            dao.contains("deleteStalePlaylistEpgNegativeMatches") &&
                dao.contains("epgUrl LIKE 'no-match:%'") &&
                dao.contains("AND epgUrl != :keepKey")
        )
        assertTrue(
            repository.contains(
                "dao.deleteStalePlaylistEpgNegativeMatches(playlistUrl, negativeKey)"
            )
        )
    }
}
