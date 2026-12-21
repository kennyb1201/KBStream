package com.kennyb1201.kbstream.ui.trakt

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The two surfaces the connect screens gained, pinned where they belong.
 *
 * The QR exists only while linking: the connected state has no code left to
 * enter, and drawing a scanner beside a finished account would be noise. The
 * counts row exists only on Trakt's screen, is fed by a null-hiding read, and
 * is requested once per screen entry rather than per recomposition. Simkl's
 * counts stay exactly as they were - this spec added a QR to it, not a redesign.
 *
 * Read out of source for the placement rules (a Compose render needs a host and
 * an activity), with the bitmap itself exercised directly in
 * `QrCodeEncodingTest` and the count rule in `TraktWatchedCountsTest`.
 */
class TraktConnectSurfacesContractTest {

    private val traktTv = source("ui/trakt/TraktConnectScreen.kt")
    private val traktMobile = source("ui/mobile/TraktConnectScreenMobile.kt")
    private val simklTv = source("ui/simkl/SimklConnectScreen.kt")
    private val simklMobile = source("ui/mobile/SimklConnectScreenMobile.kt")
    private val viewModel = source("ui/trakt/TraktViewModel.kt")
    private val repository = source("data/trakt/TraktRepository.kt")

    @Test
    fun `both Trakt screens draw the QR only inside the linking branch`() {
        listOf("TV" to traktTv, "mobile" to traktMobile).forEach { (name, source) ->
            assertEquals("$name: exactly one QR, in the linking state", 1, occurrences(source, "KBQrCode("))

            val qr = source.indexOf("KBQrCode(")
            val opening = source.lastIndexOf("verificationUrl?.let", qr)
            assertTrue(
                "$name: the QR must sit inside the verificationUrl?.let block",
                opening in 0 until qr
            )
            val between = source.substring(opening, qr)
            assertFalse(
                "$name: the QR must not also be reachable from the connected branch",
                between.contains("isConnected")
            )
        }
    }

    @Test
    fun `both Simkl screens draw the QR only inside the linking branch`() {
        listOf("TV" to simklTv, "mobile" to simklMobile).forEach { (name, source) ->
            assertEquals("$name: exactly one QR, in the linking state", 1, occurrences(source, "KBQrCode("))

            val qr = source.indexOf("KBQrCode(")
            val opening = source.lastIndexOf("verificationUrl?.let", qr)
            assertTrue(
                "$name: the QR must sit inside the verificationUrl?.let block",
                opening in 0 until qr
            )
            val between = source.substring(opening, qr)
            assertFalse(
                "$name: the QR must not also be reachable from the connected branch",
                between.contains("isConnected")
            )
        }
    }

    @Test
    fun `the TV linking state keeps the QR and the code in one row`() {
        listOf("Trakt" to traktTv, "Simkl" to simklTv).forEach { (name, source) ->
            val qr = source.indexOf("KBQrCode(url = url, size = 140.dp)")
            assertTrue("$name: the TV QR must be the compact 140dp panel", qr > 0)

            val rowOpening = source.lastIndexOf("Row(", qr)
            assertTrue("$name: the QR must be laid out in a Row", rowOpening in 0 until qr)
            val rowSoFar = source.substring(rowOpening, qr)
            assertTrue(
                "$name: the Row is the QR-beside-code layout, not a stack",
                rowSoFar.contains("Arrangement.spacedBy(12.dp)") &&
                    rowSoFar.contains("verticalAlignment = Alignment.CenterVertically")
            )
            assertTrue(
                "$name: and it is a focus target, so Down can land on the pair",
                rowSoFar.contains(".focusable()")
            )
            assertTrue(
                "$name: a non-button stop must show it holds the D-pad",
                rowSoFar.contains(".onFocusChanged") && rowSoFar.contains(".border(")
            )

            val afterQr = source.substring(qr, (qr + 1400).coerceAtMost(source.length))
            val codeLabel = if (name == "Simkl") "R.string.simkl_code_label" else "R.string.trakt_code_label"
            assertTrue(
                "$name: the code shares that Row, weighted into the space beside the QR",
                afterQr.contains(".weight(1f)") &&
                    afterQr.contains(codeLabel)
            )
            assertTrue(
                "$name: directional search stays on the page, not in the nav rail",
                source.contains(".focusGroup()")
            )
        }
    }

    @Test
    fun `the QR panel is content sized so it can sit beside the code`() {
        val qrPanel = source("ui/components/KBQrCode.kt")
        assertFalse(
            "a full-width panel would consume the row it has to share",
            qrPanel.contains(".fillMaxWidth()")
        )
        assertTrue(
            "the TV default is the compact size the Row budget assumes",
            qrPanel.contains("size: Dp = 140.dp")
        )
    }

    @Test
    fun `Trakt's counts row is hidden when the read answers nothing`() {
        listOf("TV" to traktTv, "mobile" to traktMobile).forEach { (name, source) ->
            assertTrue(
                "$name: the counts row must be gated on a nullable read",
                source.contains("uiState.watchedCounts?.let")
            )
            assertTrue(
                "$name: and drawn through the shared two-tile row",
                source.contains("TraktWatchedCountsRow(counts = counts)")
            )
            assertFalse(
                "$name: an absent read must not become a zero row",
                source.contains("watchedCounts ?: TraktWatchedCounts")
            )
        }
    }

    @Test
    fun `the counts read happens once per screen entry`() {
        listOf("TV" to traktTv, "mobile" to traktMobile).forEach { (name, source) ->
            val effect = source.substringAfter("LaunchedEffect(uiState.isConnected)")
            assertTrue(
                "$name: the entry effect is what asks for the counts",
                effect.contains("vm.refreshWatchedCounts()")
            )
            assertFalse(
                "$name: the fetch must not run from composition itself",
                source.contains("kotlinx.coroutines.launch") ||
                    source.contains("GlobalScope")
            )
        }
    }

    @Test
    fun `the view model asks once and keeps a failure as null`() {
        val refresh = viewModel
            .substringAfter("fun refreshWatchedCounts()")
            .substringBefore("fun startConnect()")

        assertEquals("one read per request, not a poll", 1, occurrences(refresh, "repository.watchedCounts()"))
        assertTrue("a failure is taken as null", refresh.contains("getOrNull()"))
        assertTrue(
            "and stored as the row-hiding null",
            refresh.contains("watchedCounts = counts")
        )
        assertTrue(
            "a disconnect must not be followed by the old account's tiles",
            viewModel.substringAfter("fun disconnect()").contains("countsJob?.cancel()")
        )
    }

    @Test
    fun `the counts read walks every page and hides a failed one`() {
        val body = repository
            .substringAfter("suspend fun watchedCounts()")
            .substringBefore("suspend fun playbackSessions()")

        assertEquals(
            "both halves go through the one paging helper, not a single call",
            2,
            occurrences(body, "readAllWatchedPages(")
        )
        assertTrue(
            "the movie read asks for a page and the Trakt page size",
            body.contains("api.watchedMovies(authorization, page = page, limit = limit)")
        )
        assertTrue(
            "and so does the show read",
            body.contains("api.watchedShows(authorization, page = page, limit = limit)")
        )
        assertEquals(
            "a failed page hides the row instead of counting what arrived",
            2,
            occurrences(body, "\n        ) ?: return null")
        )
        assertTrue(
            "the tiles are the complete lists' sizes",
            body.contains("traktWatchedCounts(movies = movies, shows = shows)")
        )
    }

    @Test
    fun `the watched-shows read asks for the episode breakdown`() {
        val api = source("data/trakt/TraktApiService.kt")
        val call = api
            .substringAfter("suspend fun watchedShows(")
            .substringBefore("): Response<")

        assertTrue(
            "Trakt's 2026-06-30 change returns NO seasons without extended=progress " +
                "(live account, July 2026: 100 shows / 0 seasons / 0 episodes without it, " +
                "1,235 episodes with it), so every per-episode consumer - Continue " +
                "Watching's union, [TraktShowWatch.episodes], the watched keys - was " +
                "reading an empty payload from a call that still reported success",
            call.contains("@Query(\"extended\") extended: String = \"progress\"")
        )
        assertFalse(
            "and full is not a substitute on this route: it no longer carries the " +
                "breakdown, and it never carries the season rows",
            call.contains("extended: String = \"full\"")
        )
    }

    @Test
    fun `both watched reads carry page and limit`() {
        val api = source("data/trakt/TraktApiService.kt")
        listOf("watchedShows", "watchedMovies").forEach { name ->
            val call = api
                .substringAfter("suspend fun $name(")
                .substringBefore("): Response<")
            assertTrue(
                "$name must ask for a page, or Trakt answers page 1 forever",
                call.contains("@Query(\"page\") page: Int = 1")
            )
            assertTrue(
                "$name must name the page size the loop assumes",
                call.contains("@Query(\"limit\") limit: Int = 100")
            )
        }
    }

    @Test
    fun `Simkl's counts rows are untouched`() {
        assertTrue("TV Simkl still draws its own two-tile row", simklTv.contains("SimklWatchedCountsRow(counts = counts)"))
        assertTrue("mobile Simkl still draws its own tiles", simklMobile.contains("SimklCountTile("))
        assertFalse("and it did not become Trakt's row", simklTv.contains("TraktWatchedCountsRow"))
        assertFalse(simklMobile.contains("TraktWatchedCountsRow"))
    }

    private fun occurrences(haystack: String, needle: String): Int =
        Regex(Regex.escape(needle)).findAll(haystack).count()

    private fun source(relative: String): String {
        val file = File(sourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun sourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }
}
