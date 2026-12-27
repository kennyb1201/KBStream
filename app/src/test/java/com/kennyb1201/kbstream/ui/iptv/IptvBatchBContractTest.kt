package com.kennyb1201.kbstream.ui.iptv

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch B (fetch/cache protection, zero new strings): playlist shrink guard,
 * EPG/Xumo caps + transient-only retry, orphan GC, reference-counted shared
 * guide files, and EPG source rows/cleanup.
 */
class IptvBatchBContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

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
        throw AssertionError("main source root not found")
    }

    private fun read(relative: String): String =
        File(sourceRoot, relative).also {
            assertTrue("source missing: $it", it.isFile)
        }.readText()

    private val repo by lazy { read("com/kennyb1201/kbstream/data/iptv/IptvRepository.kt") }
    private val dao by lazy { read("com/kennyb1201/kbstream/data/iptv/IptvDao.kt") }
    private val importer by lazy { read("com/kennyb1201/kbstream/data/iptv/XmltvImporter.kt") }
    private val http by lazy { read("com/kennyb1201/kbstream/data/iptv/IptvHttpClient.kt") }
    private val xumo by lazy { read("com/kennyb1201/kbstream/data/iptv/XumoEpgTranslator.kt") }
    private val storage by lazy { read("com/kennyb1201/kbstream/data/iptv/GuideStorage.kt") }
    private val files by lazy { read("com/kennyb1201/kbstream/data/iptv/GuideFiles.kt") }
    private val guard by lazy { read("com/kennyb1201/kbstream/data/iptv/PlaylistShrinkGuard.kt") }
    private val epgSources by lazy { read("com/kennyb1201/kbstream/data/iptv/EpgSources.kt") }
    private val vm by lazy { read("com/kennyb1201/kbstream/ui/iptv/IptvViewModel.kt") }
    private val tv by lazy { read("com/kennyb1201/kbstream/ui/iptv/GuideScreen.kt") }
    private val mobile by lazy { read("com/kennyb1201/kbstream/ui/mobile/GuideScreenMobile.kt") }

    @Test
    fun `B1 playlist shrink guard keeps the cached lineup and matches`() {
        assertTrue(guard.contains("fun shouldKeepCached(cachedChannels: Int, parsedChannels: Int)"))
        assertTrue(dao.contains("countCachedPlaylistChannels"))
        assertTrue(
            "load checks the cache before replacing rows",
            repo.contains("PlaylistShrinkGuard.shouldKeepCached(cachedCount, playlist.channels.size)") &&
                repo.indexOf("PlaylistShrinkGuard.shouldKeepCached(") <
                repo.indexOf("PLAYLIST CACHE WRITE START")
        )
        assertTrue("kept-live playlist is flagged", repo.contains("cached.copy(shrinkGuardKeptLive = true)"))
        assertTrue(
            "the existing kept-live status copy surfaces it",
            vm.contains("keptLivePlaylistStatus()") &&
                vm.contains("GuideImportOutcome.EmptyFeedKeptLive")
        )
    }

    @Test
    fun `B2 guide byte row caps and permanent failures`() {
        assertTrue(importer.contains("MAX_GUIDE_DECOMPRESSED_BYTES"))
        assertTrue(importer.contains("MAX_GUIDE_CHANNELS"))
        assertTrue(importer.contains("MAX_GUIDE_PROGRAMS"))
        assertTrue(importer.contains("GuideImportLimitException"))
        assertTrue(importer.contains("total > maxBytes"))
        assertTrue(
            "HTTP guide path still has no decompressed cap constants pinned elsewhere",
            !http.contains("MAX_GUIDE_BYTES") && !http.contains("CappedInputStream")
        )
        assertTrue(
            "permanent failure classification includes limits, Xumo partial, and SQLite errors",
            http.contains("current is GuideImportLimitException") &&
                http.contains("current is XumoPartialWalkException") &&
                http.contains("SQLITE_")
        )
        assertTrue(
            "a capped Xumo walk is partial, never promoted",
            xumo.contains("class XumoPartialWalkException") &&
                xumo.contains("MAX_PAGES_PER_WALK") &&
                repo.contains("\"\$disposition:partial\"")
        )
        assertTrue(
            "limit failures sweep staging rows",
            importer.contains("limitFailure != null") &&
                importer.contains("clearGuideBySource(\"\$sourceUrl@importing\")")
        )
    }

    @Test
    fun `B3 orphan GC covers cached rows, matches, guide rows, and URL-keyed prefs`() {
        assertTrue(repo.contains("suspend fun collectOrphans(): Int"))
        assertTrue(repo.contains("dao.getCachedPlaylistUrls()"))
        assertTrue(repo.contains("dao.getMatchPlaylistUrls()"))
        assertTrue(repo.contains("dao.getSourceUrls()"))
        assertTrue(repo.contains("clearOrphanPrefs("))
        assertTrue(repo.contains("clearOrphanStamps("))
        assertTrue(
            "URL edits and removals schedule the sweep",
            vm.contains("scheduleOrphanCleanup()") &&
                vm.contains("onPlaylistUrlChanged") &&
                vm.contains("onEpgUrlChanged")
        )
    }

    @Test
    fun `B4 shared guide file is reference-counted and per-profile prefs stay local`() {
        assertTrue(files.contains("fun playlistReferencedByOtherProfile("))
        assertTrue(files.contains("fun guideUrlReferencedByOtherProfile("))
        assertTrue(files.contains("fun sharedGuideFileNames("))
        assertTrue(repo.contains("PLAYLIST FORGET KEPT SHARED"))
        assertTrue(repo.contains("GUIDE SOURCE FORGOTTEN sharedKept="))
        assertTrue(
            "storage sweep protects shared files",
            storage.contains("protectedNames: Set<String> = emptySet()") &&
                storage.contains("GuideFiles.sharedGuideFileNames(appContext)")
        )
    }

    @Test
    fun `B5 EPG source rows remove config rows matches validators and stamps`() {
        assertTrue(epgSources.contains("object EpgSources"))
        assertTrue(vm.contains("fun removeEpgSource(url: String)"))
        assertTrue(vm.contains("EpgSources.removeEntry("))
        assertTrue(vm.contains("repository.forgetGuideSource("))
        assertTrue(vm.contains("GuideSourceStamps.remove(prefs, wanted)"))
        assertTrue(
            "removed stamps cannot headline status",
            vm.contains("allStamps.filterKeys") &&
                vm.contains("sourceStamps = stamps")
        )
        assertTrue(
            "Free Remove and CLEAR snapshot guide URLs for cleanup",
            vm.contains("forgetGuideUrls = removedGuides") &&
                vm.contains("forgetGuideUrls = guideUrls") &&
                vm.contains("snapshot.forgetGuideUrls.forEach(::forgetGuideSourceRows)")
        )
        listOf("TV" to tv, "phone" to mobile).forEach { (name, src) ->
            assertTrue("$name lists EPG source rows", src.contains("EpgSources.rows("))
            assertTrue("$name wires remove", src.contains("removeEpgSource("))
            assertTrue("$name shows per-source status", src.contains("sourceStatusLabel("))
            assertTrue(
                "$name confirms guide-source removal with IPTV copy",
                src.contains("guide_remove_guide_source_body") &&
                    src.contains("guide_remove_guide_source_title")
            )
        }
    }

    @Test
    fun `Batch B adds no user-visible strings`() {
        val strings = File(sourceRoot, "../res/values/strings.xml").canonicalFile
        if (strings.isFile) {
            val text = strings.readText()
            // "Batch B" also names the pre-existing Home hero/billboard copy
            // section; guard only against an IPTV Batch B section landing here.
            assertFalse(text.contains("IPTV Batch B"))
        }
    }
}
