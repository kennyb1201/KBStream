package com.kennyb1201.kbstream.domain.streamengine

import com.kennyb1201.kbstream.data.addon.Stream
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The 6918 press: a silent foreign file beat English rows, because the language
 * model could not tell a foreign dub from a silent row, and the fast window
 * closed the collection while AIOStreams was still out.
 *
 * These two rules are the floor under every other fence in the spec:
 *
 *  - four tiers, so a rule can say "never cross from English-bearing to
 *    foreign-declaring" (F2);
 *  - a head releases the debrid hold only when it is proven debrid AND plainly
 *    English, so a dub or silent head waits for the add-on the ranker would put
 *    first (F1).
 */
class AutoplayLanguageTierTest {

    private val hash = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"

    private fun row(title: String, hash: String? = null, url: String? = "https://cdn/f.mp4") =
        Stream(title = title, name = title, url = url, infoHash = hash)

    private fun tier(title: String) = StreamRanker.languageClass(row(title), "en")

    @Test
    fun `generic dubbed with no named language is the preferred-language dub`() {
        // Batch E3: a bare dub marker names no foreign language; it reads as
        // the preferred-language dub, not a sunk foreign-audio row.
        assertTrue(tier("[Dubbin…] 1080p") == StreamRanker.LANG_ENGLISH)
        assertTrue(
            "a generic dub is not sunk with known-bad",
            !StreamRanker.isKnownBadStream(row("[Dubbin…] 1080p"), "en")
        )
    }

    @Test
    fun `an english-plus-dubbing tag is the dub tier, never plain english`() {
        // The pasted #2 row. `eng` declared English, so the old class said full
        // English and the ranker believed it was an honest copy.
        assertTrue(tier("[ENG-Dubbing PL] 1080p") == StreamRanker.LANG_DUB)
        assertTrue(tier("Movie 1080p DUBBED PL") == StreamRanker.LANG_FOREIGN)
        assertTrue(tier("Show S01E01 [Hindi & English] Dual Audio") == StreamRanker.LANG_DUB)
    }

    @Test
    fun `silent and english are their own tiers`() {
        assertTrue(
            "a scene name that says nothing about audio is silent",
            tier("Show.S01E09.1080p.WEB-DL.x264") == StreamRanker.LANG_SILENT
        )
        assertTrue(
            "an ENG tag is plain English (a bare `en` only counts inside a list tag)",
            tier("Show.S01E09.1080p.ENG.WEB-DL") == StreamRanker.LANG_ENGLISH
        )
    }

    @Test
    fun `only a proven debrid english head releases the hold`() {
        val addons = DebridAddons.normalizedIds()
        val aiostreams = "https://aiostreams.elfhosted.com/manifest.json"
        val cached = setOf(hash)

        assertTrue(
            "a cached hash that plainly says English is the press-1 shape: " +
                "it may start fast",
            AutoPlayQuality.headReleasesHold(
                head = row("Show.S01E09.1080p.ENG", hash = hash, url = null),
                addonOf = { aiostreams },
                debridAddons = addons,
                cachedHashes = cached
            )
        )
        assertFalse(
            "the same hash with a dub marker must wait for the add-on still out",
            AutoPlayQuality.headReleasesHold(
                head = row("[ENG-Dubbing PL] 1080p", hash = hash, url = null),
                addonOf = { aiostreams },
                debridAddons = addons,
                cachedHashes = cached
            )
        )
        assertFalse(
            "and a silent head never releases it",
            AutoPlayQuality.headReleasesHold(
                head = row("Show.S01E09.1080p", hash = hash, url = null),
                addonOf = { aiostreams },
                debridAddons = addons,
                cachedHashes = cached
            )
        )
        assertFalse(
            "a plain HTTP row is not debrid class, whatever language it names",
            AutoPlayQuality.headReleasesHold(
                head = row("Show.S01E09.1080p.ENG"),
                addonOf = { "http-addon" },
                debridAddons = addons,
                cachedHashes = cached
            )
        )
    }

    @Test
    fun `the word a paste reads matches the tier`() {
        assertTrue(AutoPlayQuality.languageWord(row("Show 1080p ENG")) == "english")
        assertTrue(AutoPlayQuality.languageWord(row("[ENG-Dubbing PL] 1080p")) == "dub")
        assertTrue(AutoPlayQuality.languageWord(row("Show 1080p")) == "silent")
        assertTrue(AutoPlayQuality.languageWord(row("[Dubbin…] 1080p")) == "english")
    }
}
