package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The external player gets the subtitle KBStream fetched (spec 2026-11-29).
 *
 * Embedded MKV subtitles always survived - the external app reads those out of
 * the container itself. Only the track KBStream fetched (an addon offer, or the
 * OpenSubtitles fallback) was dropped: nothing ever put it on the hand-off
 * intent, and the two players' documented extras (`subtitles_location` for VLC,
 * `subs` / `subs.name` / `subs.filename` / `subs.enable` for MX Player) were
 * never set.
 *
 * Four separate things have to hold, and missing any ONE puts the field report
 * straight back: the resolve (by the in-app pick rule, bounded), the transport
 * (a `file://` cache path cannot cross - it must be a FileProvider
 * `content://` URI with a read grant), the intent extras, and the log line that
 * tells "nothing resolved" from "resolved but invisible".
 */
class ExternalPlayerSubtitleContractTest {

    private val projectRoot: File by lazy { findProjectRoot() }

    private fun findProjectRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/AndroidManifest.xml")
                if (candidate.isFile) return File(dir, prefix.trimEnd('/'))
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "project root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private fun source(relative: String): String {
        val file = File(projectRoot, relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private val engine: String
        get() = source("src/main/java/com/kennyb1201/kbstream/data/player/ExternalPlayer.kt")

    private val activity: String
        get() = source("src/main/java/com/kennyb1201/kbstream/ui/player/ExternalPlayerActivity.kt")

    private fun between(text: String, from: String, to: String): String {
        val start = text.indexOf(from)
        assertTrue("missing anchor: $from", start >= 0)
        val end = text.indexOf(to, start + from.length)
        assertTrue("missing anchor after $from: $to", end > start)
        return text.substring(start, end)
    }

    // ── F4: the per-player extras ───────────────────────────────────────────

    @Test
    fun `the view intent carries both players' subtitle extras`() {
        val launch = between(engine, "fun launchIntent(", "/**\n     * The hand-off to a scheme-only player")

        assertTrue(
            "the hand-off must be able to take a subtitle",
            launch.contains("subtitleUri: Uri? = null") &&
                launch.contains("subtitleLabel: String? = null") &&
                launch.contains("subtitleFileName: String? = null")
        )

        // Written inside `subtitleUri?.let`, so a null subtitle puts none of them.
        val forwarded = launch.substringAfter("subtitleUri?.let { uri ->")
        listOf(
            "\"subtitles_location\"",
            "\"subs\"",
            "\"subs.name\"",
            "\"subs.filename\"",
            "\"subs.enable\""
        ).forEach { extra ->
            assertTrue("the hand-off must set $extra when a subtitle resolved", forwarded.contains(extra))
        }
        assertTrue(
            "and the read grant the shared file needs rides the intent",
            forwarded.contains("Intent.FLAG_GRANT_READ_URI_PERMISSION")
        )
    }

    @Test
    fun `the scheme-only path still carries no subtitle`() {
        val scheme = between(engine, "private fun schemeLaunchIntent(", "VidHub's `/play` request URL")
        assertFalse(
            "VidHub's /play URL has no subtitle field - do not invent one",
            scheme.contains("subtitleUri") || scheme.contains("subtitles_location")
        )
    }

    // ── F1/F2: the resolve, by the in-app rule ─────────────────────────────

    @Test
    fun `the resolve reuses the in-app pick rule and falls back only after it`() {
        val resolve = between(
            activity,
            "private suspend fun resolveHandoffSubtitle()",
            "private fun preferredSubtitleLanguage()"
        )

        assertTrue(
            "the forced/off gate is the in-app mode rule",
            resolve.contains("SubtitleModeRules.normalized(AppPreferences.getSubtitleMode(this))") &&
                resolve.contains("SubtitleModeRules.ON")
        )
        assertTrue(
            "G5: matching addon offers are ranked best-first by the shared rule",
            resolve.contains("AutoSubtitleRules.rankAddonOffers(offers, preferred)")
        )
        assertTrue(
            "G5: a failed offer falls through to the next ranked candidate, not straight out",
            resolve.contains("for (offer in candidates)") &&
                resolve.indexOf("downloadAddonSubtitle(offer.url)") in
                resolve.indexOf("for (offer in candidates)")..resolve.indexOf("resolveOpenSubtitlesHandoffSubtitle(")
        )
        assertFalse(
            "never fall back to another language: a stated preference is a requirement",
            resolve.contains("offers.first()") || resolve.contains("offers.firstOrNull()")
        )
        assertTrue(
            "the offer is downloaded through the existing cache-aware downloader",
            resolve.contains("downloadAddonSubtitle(offer.url)")
        )
        val download =
            between(activity, "private suspend fun downloadAddonSubtitle(", "private suspend fun resolveOpenSubtitlesHandoffSubtitle(")
        assertTrue(
            "which is the shared one-off read of the subtitle cache",
            download.contains("AddonSubtitleSource.download(this@ExternalPlayerActivity, url)")
        )

        val addonAt = resolve.indexOf("addonHandoffOffers()")
        val openSubtitlesAt = resolve.indexOf("resolveOpenSubtitlesHandoffSubtitle(")
        assertTrue(
            "OpenSubtitles is the fallback, only reached after the addon leg left no track",
            addonAt in 0 until openSubtitlesAt
        )
    }

    @Test
    fun `the OpenSubtitles leg keeps its gates and validates before handing over`() {
        val fallback = between(
            activity,
            "private suspend fun resolveOpenSubtitlesHandoffSubtitle(",
            "private fun shareSubtitle("
        )

        listOf(
            "AppPreferences.getAutoFetchSubtitles(this)",
            "AppPreferences.getOpensubtitlesApiKey(this).isBlank()",
            "SubtitlePrefetch.get(this, queryTitle, season, episode, preferred)",
            "AutoSubtitleRules.pick(results, preferred)",
            "SubtitleSearchHelper.search(",
            "SubtitleSearchHelper.isUsableSubtitleBody(",
            "SubtitleSearchHelper.toCacheUri("
        ).forEach { gate ->
            assertTrue("the fallback must keep $gate", fallback.contains(gate))
        }
        assertTrue(
            "and a prefetch the in-app engine already made answers first",
            fallback.indexOf("SubtitlePrefetch.get(") < fallback.indexOf("SubtitleSearchHelper.search(")
        )
    }

    // ── F3: the transport ──────────────────────────────────────────────────

    @Test
    fun `the cache file crosses as a FileProvider URI, granted and revoked`() {
        val share = between(activity, "private fun shareSubtitle(", "private fun revokeSubtitleGrant()")
        assertTrue(
            "a file:// cache path is unreadable by the recipient - it must be a content:// URI",
            share.contains("FileProvider.getUriForFile(") &&
                share.contains("\"\$packageName.updateprovider\"")
        )
        assertTrue(
            "and a concrete target needs an explicit read grant: the intent flag does not " +
                "cover a URI in an extra",
            share.contains("grantUriPermission(") &&
                share.contains("Intent.FLAG_GRANT_READ_URI_PERMISSION")
        )

        val handOff = between(activity, "private fun handOff(", "// ── The fetched subtitle")
        assertTrue(
            "the hand-off forwards what the resolve produced",
            handOff.contains("launchIntent(") &&
                handOff.contains("subtitleUri = forwarded?.uri")
        )
        assertTrue(
            "and the chooser case gets the URI as ClipData, so the grant follows whichever app answers",
            handOff.contains("ClipData.newRawUri(")
        )

        val returned = between(activity, "private fun onHandoffReturned(", "val reportedPosition")
        assertTrue("the grant is dropped when the viewer comes back", returned.contains("revokeSubtitleGrant()"))
        val destroy = between(activity, "override fun onDestroy()", "// ── Intent")
        assertTrue("and on destroy as a backstop", destroy.contains("revokeSubtitleGrant()"))
    }

    @Test
    fun `the provider exposes the subtitle cache and keeps its authority`() {
        val paths = source("src/main/res/xml/update_file_paths.xml")
        assertTrue(
            "the subtitle cache must be shareable through the existing provider",
            paths.contains("name=\"subs\"") && paths.contains("path=\"kbstream_subs/\"")
        )
        assertTrue(
            "and the paths the updater and the share card depend on are untouched",
            paths.contains("name=\"updates\"") && paths.contains("name=\"share\"")
        )
        val manifest = source("src/main/AndroidManifest.xml")
        assertTrue(
            "the provider authority must not be renamed",
            manifest.contains("android:authorities=\"\${packageName}.updateprovider\"")
        )
    }

    // ── F5/F6: bounded, concurrent, and logged ─────────────────────────────

    @Test
    fun `the resolve is bounded, concurrent with the segment lookup, and logged`() {
        val start = between(activity, "private fun startHandoff()", "/**\n     * The hand-off card")
        assertTrue(
            "the resolve hangs off the hand-off's own launch, bounded by its own timeout",
            start.contains("async {") &&
                start.contains("withTimeoutOrNull(SUBTITLE_RESOLVE_TIMEOUT_MS)")
        )
        assertTrue(
            "and a timeout hands over without a subtitle rather than never handing over",
            start.contains("HandoffSubtitle.None(\"timeout\")")
        )
        assertTrue(
            "the resolved track is awaited before both hand-off paths",
            start.contains("subtitle.await()") &&
                start.indexOf("subtitle.await()") > start.indexOf("async {")
        )

        val handOff = between(activity, "private fun handOff(", "// ── The fetched subtitle")
        assertTrue(
            "the hand-off line names the subtitle outcome, so a paste can tell the two failures apart",
            handOff.contains("outcome.describe()")
        )
        assertTrue(
            "and the session trace carries it too",
            handOff.contains("PlaybackSessionTrace.note(")
        )
    }
}
