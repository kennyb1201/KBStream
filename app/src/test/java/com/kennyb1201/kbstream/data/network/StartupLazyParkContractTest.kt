package com.kennyb1201.kbstream.data.network

import com.kennyb1201.kbstream.data.anime.KitsuReadGuard
import com.kennyb1201.kbstream.data.bingecat.BingeCatReadGuard
import com.kennyb1201.kbstream.data.bingecat.BingeCatWriteGuard
import com.kennyb1201.kbstream.data.mal.MalRateGuard
import com.kennyb1201.kbstream.data.simkl.SimklParkStore
import com.kennyb1201.kbstream.data.simkl.SimklRatingGuard
import com.kennyb1201.kbstream.data.tmdb.TmdbReadGuard
import com.kennyb1201.kbstream.data.trakt.TraktRateGuard
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** F9: startup does no disk reads for park guards, and addon stacks are lazy. */
class StartupLazyParkContractTest {

    private class CountingStore(private val untilMs: Long) : ParkUntilStore {
        var reads = 0
        var writes = 0

        override fun readParkUntilMs(): Long {
            reads += 1
            return untilMs
        }

        override fun writeParkUntilMs(untilMs: Long) {
            writes += 1
        }
    }

    private class CountingSimklStore : SimklParkStore {
        var reads = 0

        override fun readParkUntilMs(): Long {
            reads += 1
            return 1_030_000L
        }

        override fun writeParkUntilMs(untilMs: Long) = Unit
    }

    private fun source(path: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "$prefix" + "src/main/java/" + path)
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $path")
    }

    @Test
    fun `park store attach never reads disk, but the first gate check honors the park`() {
        val now = 1_000_000L
        val store = CountingStore(now + 30_000L)

        val tmdb = TmdbReadGuard(clock = { now })
        tmdb.attachParkStore(store)
        assertEquals("TMDB attach reads nothing", 0, store.reads)
        assertEquals(30_000L, tmdb.parkedForMs(now))
        assertEquals("first check reads once", 1, store.reads)

        val kitsu = KitsuReadGuard(clock = { now })
        kitsu.attachParkStore(store)
        assertEquals("Kitsu attach reads nothing", 1, store.reads)
        assertEquals(30_000L, kitsu.parkedForMs())
        assertEquals(2, store.reads)

        val mal = MalRateGuard(clock = { now })
        mal.attachParkStore(store)
        assertEquals("MAL attach reads nothing", 2, store.reads)
        assertEquals(30_000L, mal.parkedForMs())
        assertEquals(3, store.reads)

        val trakt = TraktRateGuard(clock = { now })
        trakt.attachParkStore(store)
        assertEquals("Trakt attach reads nothing", 3, store.reads)
        assertTrue(trakt.isBlocked())
        assertEquals(4, store.reads)

        val simkl = SimklRatingGuard(minSpacingMs = 0L, clock = { now })
        val simklStore = CountingSimklStore()
        simkl.attachParkStore(simklStore)
        assertEquals("Simkl attach reads nothing", 0, simklStore.reads)
        assertFalse("tryAcquire honors the persisted park", simkl.tryAcquire())
        assertEquals(1, simklStore.reads)

        val bcRead = BingeCatReadGuard(clock = { now })
        bcRead.attachParkStore(store)
        assertEquals("BingeCat read attach reads nothing", 4, store.reads)
        assertEquals(30_000L, bcRead.parkedForMs())
        assertEquals(5, store.reads)

        val bcWrite = BingeCatWriteGuard(clock = { now })
        bcWrite.attachParkStore(store)
        assertEquals("BingeCat write attach reads nothing", 5, store.reads)
        assertEquals(30_000L, bcWrite.parkedForMs())
        assertEquals(6, store.reads)
    }

    @Test
    fun `no guard attach body reads its store`() {
        mapOf(
            "com/kennyb1201/kbstream/data/bingecat/BingeCatReadGuard.kt" to "ensureLoaded(",
            "com/kennyb1201/kbstream/data/bingecat/BingeCatWriteGuard.kt" to "ensureLoaded(",
            "com/kennyb1201/kbstream/data/tmdb/TmdbReadPark.kt" to "readParkUntilMs",
            "com/kennyb1201/kbstream/data/anime/KitsuReadPark.kt" to "readParkUntilMs",
            "com/kennyb1201/kbstream/data/mal/MalRateGuard.kt" to "readParkUntilMs",
            "com/kennyb1201/kbstream/data/trakt/TraktRateGuard.kt" to "readParkUntilMs",
            "com/kennyb1201/kbstream/data/simkl/SimklParkGuard.kt" to "readParkUntilMs",
            "com/kennyb1201/kbstream/data/kitsu/KitsuLibrary.kt" to "readParkUntilMs",
            "com/kennyb1201/kbstream/data/anime/AniListClient.kt" to "readParkUntilMs"
        ).forEach { (path, forbidden) ->
            val src = source(path)
            val attach = src.substringAfter("fun attachParkStore(").substringBefore("}")
            assertFalse("$path attach must not read: $forbidden", attach.contains(forbidden))
            assertTrue("$path loads lazily at a gate", src.contains("ensureLoaded()"))
        }
    }

    @Test
    fun `addon repository builds moshi, clients and apis only on first use`() {
        val src = source("com/kennyb1201/kbstream/data/addon/AddonRepository.kt")
        listOf(
            "private val moshi by lazy",
            "private val client by lazy",
            "private val api: StremioApiService by lazy",
            "private val catalogClient by lazy",
            "private val catalogApi: StremioApiService by lazy",
            "private val streamsClient by lazy",
            "private val streamsApi: StremioApiService by lazy",
            "private val searchClient by lazy",
            "private val searchApi: StremioApiService by lazy"
        ).forEach { assertTrue("lazy: $it", src.contains(it)) }
        assertFalse(
            "no eager field declares a Retrofit service outside lazy",
            Regex("private val (api|catalogApi|streamsApi|searchApi): StremioApiService =")
                .containsMatchIn(src)
        )
    }

    @Test
    fun `application attaches context before any lazy client and warms reporting`() {
        val app = source("com/kennyb1201/kbstream/MainApplication.kt")
        val onCreate = app.substringAfter("override fun onCreate()").substringBefore("private fun ")
        val contextAt = onCreate.indexOf("AppContextHolder.appContext =")
        val reportingAt = onCreate.indexOf("CrashReportPrefs.warm(this)")
        val prefsWarmAt = onCreate.indexOf("AppPreferences.warm(this)")
        val crashAt = onCreate.indexOf("initCrashReporting()")
        val parkAt = onCreate.indexOf("installSimklParkStores(this)")
        assertTrue("context attached before prefs warm", contextAt in 1 until prefsWarmAt)
        assertTrue("reporting warmed", reportingAt in 1 until crashAt)
        assertTrue("parks attached before crash reporting", parkAt in 1 until crashAt)
        val reporting = source("com/kennyb1201/kbstream/data/reporting/CrashReportPrefs.kt")
        assertTrue("opt-out read stays synchronous", reporting.contains("fun enabled(context: Context): Boolean"))
        assertTrue("opt-out read still reads the pref", reporting.contains("getBoolean(KEY_ENABLED, true)"))
    }
}
