package com.kennyb1201.kbstream.data.image

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The image pipeline's settings, and the rule that keeps the hero out of them.
 *
 * Four changes land together (spec 2026-11-20) and each is a one-liner in a
 * loader that nothing else compiles against, so a later edit can drop one and
 * the only symptom is a slower walk nobody notices: RGB_565 (F1), the decode
 * parallelism cap (F3), the art-side HTTP client (F4), and the software-bitmap
 * experiment (F6). The hero rule is the subtle half - 565 on a full-bleed
 * backdrop bands, so every request that asks for a crossfade (the documented
 * hero-class set) must opt back out.
 */
class ImagePipelineContractTest {

    private companion object {
        const val APPLICATION = "com/kennyb1201/kbstream/MainApplication.kt"
        const val IMAGE_HTTP = "com/kennyb1201/kbstream/data/image/ImageHttp.kt"
        const val PREFS = "com/kennyb1201/kbstream/data/settings/AppPreferences.kt"
        const val BACKDROP_ART = "com/kennyb1201/kbstream/data/image/BackdropArt.kt"
        const val HOME_SCREEN = "com/kennyb1201/kbstream/ui/home/HomeScreen.kt"
        const val DETAIL_SCREEN = "com/kennyb1201/kbstream/ui/detail/DetailScreen.kt"
        const val DETAIL_MOBILE =
            "com/kennyb1201/kbstream/ui/mobile/DetailScreenMobile.kt"
        const val HOME_VIEW_MODEL =
            "com/kennyb1201/kbstream/ui/home/HomeViewModel.kt"
        const val GENERATOR =
            "com/kennyb1201/kbstream/baselineprofile/BaselineProfileGenerator.kt"
    }

    private val projectRoot: File by lazy { findProjectRoot() }

    private fun findProjectRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "app/src/main/java").isDirectory) return dir
            if (File(dir, "src/main/java").isDirectory) return dir.parentFile ?: dir
            dir = dir.parentFile
        }
        throw AssertionError("project root not found from " + System.getProperty("user.dir"))
    }

    private fun mainSourceRoot(): File =
        listOf(
            File(projectRoot, "app/src/main/java"),
            File(projectRoot, "src/main/java")
        ).firstOrNull { it.isDirectory }
            ?: throw AssertionError("main source root missing under $projectRoot")

    private fun source(relative: String): String {
        val file = File(mainSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    @Test
    fun `the loader carries the four image settings`() {
        val loader = source(APPLICATION)

        assertTrue(
            "F1: the loader must allow RGB_565 - it is the whole point of the change",
            loader.contains(".allowRgb565(true)")
        )
        assertTrue(
            "F3/F11c: decodes are capped by device class, or a rail's worth of " +
                "them compete with the frame",
            loader.contains("bitmapFactoryMaxParallelism(") &&
                loader.contains("ImageDecodeParallelism.forTotalRam(")
        )
        assertTrue(
            "F6: the loader default is software - hardware is a per-request opt-in",
            loader.contains(".allowHardware(false)") &&
                !loader.contains(".allowHardware(!AppPreferences")
        )
        assertTrue(
            "F4: art must use its own client, not the default one sized for API calls",
            loader.contains("OkHttpNetworkFetcherFactory(") &&
                loader.contains("imageHttpClient")
        )
    }

    /**
     * The 0.9.650 paste's decode line, as an invariant.
     *
     * The loader caps BitmapFactory at four slots, and the two warm paths each
     * had their own permit count - three rail tiles plus two heroes = FIVE. So
     * prefetching could hold every slot and the card on screen waited for a warm
     * it would never use; the same session read `decode: ge33=274 of n=402` with
     * `duringFrame=90`. The budgets are pinned as a SUM against the loader's cap
     * rather than as two numbers, because either one can be retuned and only the
     * sum is the rule: a warm must never be able to own the decoder.
     */
    @Test
    fun `the warms cannot own every decode slot`() {
        val loader = source(APPLICATION)
        val home = source(HOME_VIEW_MODEL)

        assertTrue(
            "the loader picks its decode parallelism from the shared RAM model",
            loader.contains("ImageDecodeParallelism.forTotalRam(")
        )
        val cap = com.kennyb1201.kbstream.data.memory.ImageDecodeParallelism.NORMAL
        assertTrue("the normal-RAM decode cap stays at least two", cap >= 2)
        val hero = permits(home, "heroArtPrefetchSemaphore", HOME_VIEW_MODEL)
        val tiles = permits(home, "railTileWarmSemaphore", HOME_VIEW_MODEL)

        assertTrue(
            "hero warms ($hero) + rail-tile warms ($tiles) must stay under the " +
                "$cap decode slots, or a visible draw can queue behind its own prefetch",
            hero + tiles < cap
        )
        assertTrue(
            "at least one slot has to stay free for what the screen is drawing: " +
                "$cap - ${hero + tiles}",
            cap - (hero + tiles) >= 1
        )
    }

    private fun permits(source: String, field: String, where: String): Int {
        val match = Regex("private val $field = Semaphore\\(permits = (\\d+)\\)")
            .find(source)
            ?: throw AssertionError("$where no longer declares $field")
        return match.groupValues[1].toInt()
    }

    /**
     * The disk cache is what makes a relaunch fast, and on the field box it was
     * parked on its 32 MB floor: `image_cache=31MB` beside 273 network loads in
     * one session. The floor is the half that matters, so it is pinned; the 2%
     * rule and the ceiling around it are pinned with it, because a device with a
     * huge cache partition must still not give the whole thing to posters.
     */
    @Test
    fun `the disk cache floor can hold more than one session's rail`() {
        val loader = source(APPLICATION)

        // The two bounds live in StorageCaps since 2026-12-08 (F6): the
        // diagnostics line that REPORTS the cap reads the same constants, so
        // the number on the paste cannot drift from the number enforced here.
        assertTrue(
            "the disk floor is 64 MB: 32 MB sat on the floor on the field box",
            loader.contains("StorageCaps.IMAGE_DISK_FLOOR_BYTES") &&
                loader.contains("StorageCaps.IMAGE_DISK_CEILING_BYTES")
        )
        val caps = source("com/kennyb1201/kbstream/data/cache/StorageCaps.kt")
        assertTrue(
            "and the floor really is 64 MB, the ceiling 256 MB",
            caps.contains("const val IMAGE_DISK_FLOOR_BYTES = 64L * 1024 * 1024") &&
                caps.contains("const val IMAGE_DISK_CEILING_BYTES = 256L * 1024 * 1024")
        )
        assertTrue(
            "and it still scales with storage",
            loader.contains("StorageCaps.IMAGE_DISK_PERCENT")
        )
    }

    @Test
    fun `the art client is wide, IPv4-first, no-delay and short-fused`() {
        val http = source(IMAGE_HTTP)

        assertTrue(
            "F4: 32 in flight / 16 per host",
            http.contains("maxRequests = IMAGE_MAX_REQUESTS") &&
                http.contains("maxRequestsPerHost = IMAGE_MAX_REQUESTS_PER_HOST") &&
                http.contains("IMAGE_MAX_REQUESTS = 32") &&
                http.contains("IMAGE_MAX_REQUESTS_PER_HOST = 16")
        )
        assertTrue(
            "F4: IPv4 is preferred but the IPv6 answer is kept, never filtered out",
            http.contains("sortedBy { address -> if (address is Inet4Address) 0 else 1 }") &&
                !http.contains("filter { it is Inet4Address }")
        )
        assertTrue("F4: TCP_NODELAY on every socket", http.contains("tcpNoDelay = true"))
        assertTrue(
            "F4: short timeouts",
            http.contains("IMAGE_CONNECT_TIMEOUT_MS = 4_000L") &&
                http.contains("IMAGE_READ_TIMEOUT_MS = 5_000L") &&
                http.contains("IMAGE_CALL_TIMEOUT_MS = 8_000L")
        )
        assertTrue(
            "F4: exactly one retry, and only for a timeout",
            http.contains("catch (timeout: SocketTimeoutException)") &&
                http.indexOf("chain.proceed(chain.request())") ==
                http.lastIndexOf("chain.proceed(chain.request())")
        )
    }

    @Test
    fun `every crossfading request also opts out of RGB_565`() {
        val sources = mainSourceRoot().walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .toList()
        var checked = 0

        sources.forEach { file ->
            val lines = file.readLines()
            lines.forEachIndexed { index, line ->
                if (!line.contains(".crossfade(true)")) return@forEachIndexed
                checked++
                val next = (index + 1 until minOf(lines.size, index + 4))
                    .map { lines[it].trim() }
                    .firstOrNull { it.isNotEmpty() && !it.startsWith("//") }
                assertTrue(
                    "F1: ${file.name}:${index + 1} fades in, so it is hero-class art and " +
                        "must stay 8888 - the next line was '$next'",
                    next != null && next.startsWith(".allowRgb565(false)")
                )
            }
        }

        assertTrue("F1: no crossfade site found at all - did the scan break?", checked > 0)
    }

    /**
     * The rescope (2026-11-21): a global hardware switch left 53MB of evicted
     * hardware bitmaps outside the cache budget, because an evicted hardware
     * bitmap's pixels are native and nothing collects them. Hardware is now
     * allowed on the surfaces a screen holds exactly one of - and those are the
     * only places allowed to ask for it.
     */
    @Test
    fun `hardware bitmaps are scoped to the full-bleed backdrops`() {
        val optIn = source(BACKDROP_ART)
        assertTrue(
            "the opt-in must follow the setting, or the row does nothing",
            optIn.contains("allowHardware(!AppPreferences.getSoftwareImageBitmaps(context))")
        )

        mapOf(
            HOME_SCREEN to "the Home hero",
            DETAIL_SCREEN to "the TV Detail hero",
            DETAIL_MOBILE to "the phone Detail hero"
        ).forEach { (file, surface) ->
            assertTrue(
                "$surface is the surface this applies to, and must opt in",
                source(file).contains(".allowBackdropHardware(context)")
            )
        }

        assertTrue(
            "the TV hero used to hard-code `.allowHardware(true)`, which is how the " +
                "software setting still left the biggest bitmap decoded in hardware",
            !source(DETAIL_SCREEN).contains(".allowHardware(true)")
        )
        assertTrue(
            "the hero's lookahead warm must ask for the SAME config as the draw it " +
                "serves, or it warms a cache entry the hero never reads",
            source(HOME_VIEW_MODEL).contains(".allowBackdropHardware(application)")
        )
    }

    @Test
    fun `the software-bitmap switch reads off by default`() {
        val prefs = source(PREFS)

        assertTrue(
            "F6: the backdrops stay hardware until the A/B says otherwise",
            prefs.contains("getBoolean(KEY_SOFTWARE_IMAGE_BITMAPS, false)")
        )
        assertTrue(
            "F6: and the row's write goes to the same key",
            prefs.contains("fun setSoftwareImageBitmaps(") &&
                prefs.contains("KEY_SOFTWARE_IMAGE_BITMAPS = \"software_image_bitmaps\"")
        )
    }

    @Test
    fun `the generator walks a rail and opens a detail`() {
        val generator = File(projectRoot, "baselineprofile/src/main/java/$GENERATOR")
        assertTrue("generator missing: $generator", generator.isFile)
        val text = generator.readText()

        assertTrue(
            "F2: a settled Home captures the rail build, not the walk",
            text.contains("KEYCODE_DPAD_RIGHT")
        )
        assertTrue(
            "F2: the Detail load path is the other half of what the meter measures",
            text.contains("KEYCODE_DPAD_CENTER") && text.contains("KEYCODE_BACK")
        )
    }
}
