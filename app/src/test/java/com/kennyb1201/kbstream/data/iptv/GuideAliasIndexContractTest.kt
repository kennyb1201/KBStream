package com.kennyb1201.kbstream.data.iptv

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch B (Guide instant load, 2026-12-19): persisted alias index wiring. */
class GuideAliasIndexContractTest {

    private fun source(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }

    @Test
    fun `alias keys persist id and name lookups without inventing new matches`() {
        val aliases = epgChannelAliasKeys(
            id = "BBC.UK",
            primaryDisplayName = "BBC One HD",
            allDisplayNames = epgAliasKeys("BBC.UK", listOf("BBC One HD", "BBC One")).joinToString("|")
        )
        assertTrue(aliases.any { it.kind == GUIDE_ALIAS_KIND_ID && it.key == epgLookupKey("BBC.UK") })
        assertTrue(aliases.any { it.kind == GUIDE_ALIAS_KIND_NAME && it.key == epgLookupKey("BBC One") })
        assertTrue(
            "the persisted keys mirror the snapshot display-name map",
            aliases.filter { it.kind == GUIDE_ALIAS_KIND_NAME }.map { it.key }.toSet() ==
                epgChannelDisplayNames(
                    "BBC.UK",
                    "BBC One HD",
                    epgAliasKeys("BBC.UK", listOf("BBC One HD", "BBC One")).joinToString("|")
                ).map(::epgLookupKey).toSet()
        )
    }

    @Test
    fun `entry resolves through the alias table and never requires a snapshot rebuild`() {
        val repository = source("com/kennyb1201/kbstream/data/iptv/IptvRepository.kt")
        val prewarm = repository.substring(
            repository.indexOf("suspend fun prewarmGuideEntryMatches("),
            repository.indexOf("fun scheduleGuideMatchBackfill(")
        )
        assertTrue(prewarm.contains("resolveMatchesViaAliasIndex("))
        assertTrue(!prewarm.contains("getOrCreateGuideSnapshot("))
        assertTrue(repository.contains("dao.getGuideAliasMatches(url, batch)"))
        assertTrue(repository.contains("dao.hasChannelAliasesForSource(url)"))
        assertTrue(repository.contains("epgChannelAliasKeys("))
    }

    @Test
    fun `background matching is prioritized, yields to playback and entry, and runs after restore and import`() {
        val repository = source("com/kennyb1201/kbstream/data/iptv/IptvRepository.kt")
        val viewModel = source("com/kennyb1201/kbstream/ui/iptv/IptvViewModel.kt")
        val worker = source("com/kennyb1201/kbstream/data/iptv/EpgRefreshWorker.kt")
        assertTrue(repository.contains("fun scheduleGuideMatchBackfill("))
        assertTrue(repository.contains("priorityChannelIds"))
        assertTrue(repository.contains("EpgWriteGate.holdWhilePlaying()"))
        assertTrue(repository.contains("GuideImportProgress.isRunning || GuideEntryTrace.isEntryInFlight()"))
        assertTrue(repository.contains("yield()"))
        assertTrue(viewModel.contains("repository.scheduleGuideMatchBackfill("))
        assertTrue(viewModel.contains("scheduleEntryHeadPrewarm()"))
        assertTrue(worker.contains("repository.importGuide(url)"))
        assertTrue(
            "warm-after-import includes matches",
            repository.contains("prewarmCachedEntryHeadMatches()")
        )
    }

    @Test
    fun `alias table has a room migration and off-entry backfill`() {
        val db = source("com/kennyb1201/kbstream/data/iptv/IptvDatabase.kt")
        val dao = source("com/kennyb1201/kbstream/data/iptv/IptvDao.kt")
        val entity = source("com/kennyb1201/kbstream/data/iptv/db/EpgChannelAliasEntity.kt")
        assertTrue(db.contains("version = 11"))
        assertTrue(db.contains("MIGRATION_10_11"))
        assertTrue(db.contains("epg_channel_aliases"))
        assertTrue(db.contains("EpgChannelAliasEntity::class"))
        assertTrue(entity.contains("Index(value = [\"sourceId\", \"aliasKey\", \"kind\"]"))
        assertTrue(dao.contains("insertChannelsRaw"))
        assertTrue(dao.contains("insertChannelAliases"))
        assertTrue(dao.contains("sourceUrlsWithChannelsMissingAliases"))
    }
}
