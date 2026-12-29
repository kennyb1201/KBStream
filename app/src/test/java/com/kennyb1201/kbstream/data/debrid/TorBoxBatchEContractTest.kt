package com.kennyb1201.kbstream.data.debrid

import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch E wiring contract: ref binding, live verify, hash shape/encoding, E4-E6 flows. */
class TorBoxBatchEContractTest {

    private fun findSourceRoot(): java.io.File {
        val prefixes = listOf("", "app/")
        var dir: java.io.File? = java.io.File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = java.io.File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        error("source root not found")
    }

    private fun source(path: String): String =
        java.io.File(findSourceRoot(), path).also {
            assertTrue("source missing: $it", it.isFile)
        }.readText()

    private fun normalized(path: String): String =
        source(path).replace(Regex("\\s+"), " ").trim()

    private val resolve = "com/kennyb1201/kbstream/data/debrid/TorBoxResolve.kt"
    private val picker = "com/kennyb1201/kbstream/data/debrid/TorBoxCloudPicker.kt"
    private val rules = "com/kennyb1201/kbstream/data/debrid/TorBoxCloudRules.kt"
    private val client = "com/kennyb1201/kbstream/data/debrid/TorBoxClient.kt"
    private val gates = "com/kennyb1201/kbstream/data/download/DownloadGates.kt"
    private val streams = "com/kennyb1201/kbstream/ui/streams/StreamsScreen.kt"
    private val mobile = "com/kennyb1201/kbstream/ui/mobile/StreamsScreenMobile.kt"
    private val main = "com/kennyb1201/kbstream/MainActivity.kt"
    private val dialog = "com/kennyb1201/kbstream/ui/settings/TorBoxCloudListDialog.kt"

    @Test
    fun `E1 cloud refs bind to issued app rows and reject addon rows before any request`() {
        val p = normalized(picker)
        assertTrue(p.contains("private val issuedRefs ="))
        assertTrue(p.contains("fun isIssuedRef(url: String?): Boolean"))
        assertTrue(p.contains("fun isIssuedRow(stream: Stream): Boolean"))
        assertTrue(p.contains("issuedRefs[url] = IssuedCloudRef(match, activeKeyFingerprint())"))
        assertTrue(p.contains("if (stream.fileIdx != match.fileId) return false"))
        assertTrue(p.contains("if (stream.behaviorHints?.filename != match.fileName) return false"))
        val r = normalized(resolve)
        assertTrue(
            r.contains(
                "if (!TorBoxCloudPicker.isIssuedRow(stream)) { return@withContext PlayableResult(null, \"not-app-row\") }"
            )
        )
        assertTrue(
            "the issued-row refusal precedes the account lookup",
            r.indexOf("isIssuedRow(stream)") < r.indexOf("TorBoxClient.verifyCloudMatch")
        )
        assertTrue(normalized(gates).contains("TorBoxCloudPicker.isCloudRow(stream) ||"))
        assertTrue(
            "download gate hides unissued cloud refs",
            normalized(gates).contains(
                "if (TorBoxCloudPicker.isCloudRow(stream) && (!TorBoxCloudPicker.isIssuedRef(stream.url) || !TorBoxCloudPicker.isIssuedRow(stream)) ) { return DownloadGate.Hidden }"
            )
        )
    }

    @Test
    fun `E2 play and delete verify the live item identity and answer stale`() {
        val r = normalized(resolve)
        assertTrue(r.contains("when (TorBoxClient.verifyCloudMatch(context, issued))"))
        assertTrue(r.contains("CloudVerifyResult.STALE ->"))
        assertTrue(r.contains("TorBoxCloudCache.invalidate()"))
        assertTrue(r.contains("PlayableResult(null, \"stale\")"))
        assertTrue(r.contains("CloudVerifyResult.UNAVAILABLE ->"))
        val c = normalized(client)
        assertTrue(c.contains("internal enum class CloudVerifyResult { LIVE, STALE, UNAVAILABLE }"))
        assertTrue(c.contains("internal fun cloudMatchIdentityMatches("))
        assertTrue(c.contains("internal fun accountItemIdentityMatches("))
        assertTrue(c.contains("suspend fun verifyCloudMatch("))
        assertTrue(c.contains("suspend fun verifyAccountItem("))
        assertTrue(c.contains("TorBoxCloudRules.sameHash(match.torrentHash, liveHash)"))
        assertTrue(c.contains("TorBoxWriteResult.Refused(\"STALE_ITEM\")"))
        val d = normalized(dialog)
        assertTrue(d.contains("STALE_ITEM"))
        assertTrue(d.contains("refreshTick"))
        assertTrue(normalized(main).contains("TorBoxCloudPicker.needsConfirm(file)"))
        assertTrue(normalized(main).contains("cloudTapConfirm = CloudTapPending(file.fileName, beginPlay)"))
    }

    @Test
    fun `E3 hashes validate by shape encode query params and keep v2 off btih`() {
        val r = normalized(resolve)
        assertTrue(r.contains("private val HEX_HASH = Regex(\"^[0-9a-f]{40}$\")"))
        assertTrue(r.contains("private val BASE32_HASH = Regex(\"^[a-z2-7]{32}$\")"))
        assertTrue(r.contains("if (HEX_HASH.matches(raw)) return raw"))
        assertTrue(r.contains("if (BASE32_HASH.matches(raw))"))
        assertTrue(r.contains("fun isV2Hash(infoHash: String?): Boolean"))
        assertTrue(r.contains("if (isV2Hash(stream.infoHash)) { return@withContext PlayableResult(null, \"unsupported-hash\") }"))
        assertTrue(r.contains("fun normalizedMagnetHash(magnet: String?): String?"))
        val c = normalized(client)
        assertTrue(c.contains("java.net.URLEncoder.encode(it, \"UTF-8\")"))
        assertTrue(c.contains("val url = \"\$BASE?hash=\$encoded&format=list&list_files=true\""))
        assertTrue(c.contains("TorBoxCachedOnly.lookupHash(raw)"))
        assertTrue(c.contains("builder.addFormDataPart(\"magnet\", \"magnet:?xt=urn:btih:\$hash\")"))
        assertTrue(normalized(rules).contains("fun sameHash("))
    }

    @Test
    fun `E4 year and media type flow into matching and complete is not series`() {
        val ru = normalized(rules)
        assertTrue(ru.contains("fun matchConfidence("))
        assertTrue(ru.contains("!explicitFileIdentity -> CloudMatchConfidence.TITLE_ONLY"))
        assertTrue(ru.contains("callerYear == null -> CloudMatchConfidence.TITLE_ONLY"))
        assertTrue(ru.contains("fun looksLikeSeries(raw: String): Boolean = EPISODE.containsMatchIn(raw)"))
        assertFalseSeriesComplete(ru)
        val detail = normalized("com/kennyb1201/kbstream/ui/detail/DetailScreen.kt")
        assertTrue(detail.contains("year = (tmdbDetail?.releaseDate ?: tmdbDetail?.firstAirDate) ?.take(4)?.toIntOrNull()"))
        assertTrue(normalized("com/kennyb1201/kbstream/ui/detail/DetailEpisodeMenu.kt").contains("year = year"))
        assertTrue(normalized("com/kennyb1201/kbstream/ui/mobile/DetailScreenMobile.kt").contains("year = (tmdbDetail?.releaseDate ?: tmdbDetail?.firstAirDate)"))
    }

    private fun assertFalseSeriesComplete(ru: String) {
        assertTrue(
            "complete alone is not an episode marker",
            !ru.contains("EPISODE = Regex(\"\\\\b(s\\\\d{1,2}") &&
                ru.contains("EPISODE_WITH_COMPLETE")
        )
    }

    @Test
    fun `E5 samples excluded resolver picks chosen fileIdx and movie picks video only`() {
        val r = normalized(resolve)
        assertTrue(r.contains("TorBoxCloudRules.isVideo(it.name) && !isExtraName(it.name)"))
        assertTrue(r.contains("videos.any { it.id == indexed.id }"))
        assertTrue(r.contains("exact.firstOrNull { (file, _) -> fileIdx != null && file.id == fileIdx }"))
        assertTrue(r.contains("equivalent.firstOrNull { (file, _) -> fileIdx != null && file.id == fileIdx }"))
        assertTrue(r.contains("fun playable(file: TorrentFile): Boolean = TorBoxCloudRules.isVideo(file.name) && !isExtraName(file.name)"))
        assertTrue(r.contains("files.firstOrNull { it.id == fileIdx && playable(it) }"))
        assertTrue(r.contains("val picked = files.filter(::playable).maxByOrNull { it.size }"))
        val ru = normalized(rules)
        assertTrue(ru.contains("val fromFile = episodeSpan(fileName) ?: return null"))
        assertTrue(ru.contains("if (season != null && span.season != season) return false"))
        val p = normalized(picker)
        assertTrue(p.contains("!TorBoxCloudRules.isSampleOrExtra(it.name)"))
        assertTrue(p.contains(".maxByOrNull { it.size }"))
    }

    @Test
    fun `E6 fuzzy cloud match confirms with filename on TV mobile and cloud taps`() {
        val p = normalized(picker)
        assertTrue(p.contains("val confidence: CloudMatchConfidence = CloudMatchConfidence.TITLE_ONLY"))
        assertTrue(p.contains("fun needsConfirm(stream: Stream): Boolean"))
        assertTrue(p.contains("fun needsConfirm(match: CloudMatch): Boolean"))
        assertTrue(normalized(rules).contains("enum class CloudMatchConfidence"))
        for (screen in listOf(streams, mobile)) {
            val s = normalized(screen)
            assertTrue("$screen intercepts fuzzy cloud rows", s.contains("TorBoxCloudPicker.needsConfirm("))
            assertTrue("$screen paints the confirm dialog", s.contains("TorBoxCloudConfirmDialog("))
            assertTrue(
                "$screen shows the matched filename",
                s.contains("fileName = pending.stream.behaviorHints?.filename ?: pending.stream.title.orEmpty()")
            )
        }
        val m = normalized(main)
        assertTrue(m.contains("TorBoxCloudConfirmDialog("))
        assertTrue(m.contains("fileName = pending.fileName"))
        assertTrue(m.contains("cloudTapConfirm = null"))
        assertTrue(normalized("com/kennyb1201/kbstream/ui/streams/TorBoxAddOfferDialog.kt").contains("internal fun TorBoxCloudConfirmDialog("))
        assertTrue(normalized(dialog).contains("cloudRowConfidence"))
    }
}
