package com.kennyb1201.kbstream.data.badges

import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.addon.StreamBehaviorHints
import com.kennyb1201.kbstream.data.debrid.TorBoxCachedBadges
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Quality and language chips on a TorBox Instant row (spec 2026-12-14).
 *
 * The field report: a hash row shows its Cached chip and nothing else, while the
 * same torrent's debrid URL row shows resolution, HDR, codec and language. The
 * audit named the leg - the badge matcher's INPUT, not the pass and not the
 * render. The pass runs over every row of the published list, and the merge has
 * always put pack chips first and one Cached last. What a hash row lacks is text:
 * it has no `url` at all, it names its release in `behaviorHints.filename`, and
 * the matcher read neither that field nor the row's link name. So the pack ran,
 * matched nothing, and only Cached was left on the row.
 *
 * These tests hold the text side and the merge that puts Cached on top of it: a
 * hash row and its URL twin must resolve the SAME chips, a row still waiting for
 * the cached answer must show its chips before that answer lands, and Cached must
 * be one chip, last, however many times the list is repainted.
 */
class InstantBadgeTextTest {

    private val fourK = StreamBadge(name = "4K", imageURL = "https://packs/4k.png")
    private val hdr = StreamBadge(name = "HDR", imageURL = "https://packs/hdr.png")
    private val hevc = StreamBadge(name = "HEVC", imageURL = "https://packs/hevc.png")
    private val english = StreamBadge(name = "EN", imageURL = "https://packs/en.png")

    private fun filter(pattern: String, badge: StreamBadge): BadgeFilter =
        BadgeFilter(regex = Regex(pattern, RegexOption.IGNORE_CASE), badge = badge)

    private fun session(vararg filters: BadgeFilter): BadgeSession =
        BadgeSession(filters.toList(), oversizedPack = false, loadMs = 0L, cacheHit = true)

    private fun pack(): BadgeSession = session(
        filter("""\b(2160p|4k|uhd)\b""", fourK),
        filter("""\b(hdr|dolby ?vision|dv)\b""", hdr),
        filter("""\b(hevc|x265)\b""", hevc),
        filter("""\b(en|eng|english)\b""", english)
    )

    private val releaseName = "Some.Show.S01E01.2160p.HDR.HEVC.ENG.mkv"

    /** The TorBox Instant shape: an infohash, no link, the release in the filename. */
    private fun instantRow(
        filename: String? = releaseName,
        name: String = "AIOStreams Instant",
        title: String? = "Instant"
    ): Stream = Stream(
        name = name,
        title = title,
        infoHash = "abc123def456",
        behaviorHints = StreamBehaviorHints(filename = filename)
    )

    /** The same torrent served as a link, which is the row the report compares to. */
    private fun urlRow(url: String = "https://cdn.example/$releaseName"): Stream =
        Stream(name = "AIOStreams", title = "Instant", url = url)

    @Test
    fun `a hash row resolves the quality and language chips its release names`() {
        val badges = pack().apply(listOf(instantRow())).single().badges

        assertEquals(listOf(fourK, hdr, hevc, english), badges)
    }

    @Test
    fun `a hash row and its debrid URL twin resolve the same chips`() {
        // F1: an Instant row must show the set an equivalent debrid URL row
        // shows. Same release, same pack, two shapes of row.
        val fromHash = pack().apply(listOf(instantRow())).single().badges
        val fromUrl = pack().apply(listOf(urlRow())).single().badges

        assertEquals(fromUrl, fromHash)
        assertTrue("the pair must say something", fromHash.isNotEmpty())
    }

    @Test
    fun `Cached goes on last and only once, however often the row is repainted`() {
        val hash = "abc123def456"
        val badged = pack().apply(listOf(instantRow()))

        // The first paint, with no cached answer yet: chips, no Cached.
        val waiting = TorBoxCachedBadges.mark(badged, emptySet()).single()
        assertEquals(listOf(fourK, hdr, hevc, english), waiting.badges)

        // The answer lands.
        val answered = TorBoxCachedBadges.mark(listOf(waiting), setOf(hash)).single()
        assertEquals(
            "pack chips first, one Cached last",
            listOf("4K", "HDR", "HEVC", "EN", TorBoxCachedBadges.BADGE_NAME),
            answered.badges.map { it.name }
        )

        // A repaint over the answered list - the late fold-in, a re-publish after
        // a tab switch - must not append it again.
        val again = TorBoxCachedBadges.mark(listOf(answered), setOf(hash)).single()
        assertEquals(answered.badges, again.badges)
        assertEquals(1, again.badges.count { it.name == TorBoxCachedBadges.BADGE_NAME })
    }

    @Test
    fun `the link contributes its file name, not its host or its query`() {
        // The ranker refuses the host and the query as scoring sinks, and a chip
        // has to agree with its verdict: an `en.` host and a `?lang=en` token must
        // not invent an English chip on a row whose release says nothing.
        val quiet = Stream(
            name = "Hoster",
            url = "https://en.example.com/files/Some.Film.mkv?lang=en&audio=eng"
        )

        assertTrue(
            "a host or query token must not produce a chip: " +
                "${pack().apply(listOf(quiet)).single().badges}",
            pack().apply(listOf(quiet)).single().badges.isEmpty()
        )
    }

    @Test
    fun `a link with no path offers its host to nobody`() {
        // The audit's finding. `substringAfterLast('/')` on a path-less URL
        // answers the HOST, so `https://en.example.com` handed the pack the word
        // the `en.` sink is made of. There is no file name in a link with no
        // path, and the rule must say so instead of reading the authority.
        listOf(
            "https://en.example.com",
            "https://en.example.com/",
            "https://en.example.com?lang=en",
            "http://eng.tracker.example"
        ).forEach { url ->
            val row = Stream(name = "Hoster", url = url)
            assertTrue(
                "$url must offer no link text",
                BadgeCandidateText.of(row) == listOf("Hoster")
            )
            assertTrue(
                "and no chip from it: ${pack().apply(listOf(row)).single().badges}",
                pack().apply(listOf(row)).single().badges.isEmpty()
            )
        }
    }

    @Test
    fun `a percent-encoded link name still matches`() {
        val row = Stream(
            name = "Hoster",
            url = "https://cdn.example/Some%20Show%20S01E01.2160p.HEVC.mkv"
        )

        assertEquals(listOf(fourK, hevc), pack().apply(listOf(row)).single().badges)
    }

    @Test
    fun `a hash row that names nothing still resolves nothing, and keeps its Cached chip`() {
        val blank = instantRow(filename = null, title = null).copy(name = "Instant")
        val marked = TorBoxCachedBadges.mark(
            pack().apply(listOf(blank)),
            setOf("abc123def456")
        ).single()

        assertEquals(
            "a pack that cannot match must never remove the Cached chip",
            listOf(TorBoxCachedBadges.BADGE_NAME),
            marked.badges.map { it.name }
        )
    }

    @Test
    fun `the matcher reads the same fields the ranker does`() {
        // One field at a time: every piece of text the ranker scores has to reach
        // the pack, or the chips disagree with the verdict about the same row.
        val fields = listOf(
            "name" to Stream(name = releaseName),
            "title" to Stream(title = releaseName),
            "description" to Stream(description = releaseName),
            "filename" to Stream(behaviorHints = StreamBehaviorHints(filename = releaseName)),
            "link" to Stream(url = "https://cdn.example/$releaseName")
        )

        fields.forEach { (field, row) ->
            assertEquals(
                "the matcher must read the row's $field",
                listOf(fourK, hdr, hevc, english),
                pack().apply(listOf(row)).single().badges
            )
        }
    }

    @Test
    fun `no field of a row is read twice as two candidates`() {
        // The same text in two fields must not become two candidates that both
        // match: chips are keyed by the badge's own identity, so the set stays.
        val doubled = Stream(name = releaseName, title = releaseName, url = "https://x/$releaseName")

        assertEquals(
            listOf(fourK, hdr, hevc, english),
            pack().apply(listOf(doubled)).single().badges
        )
    }
}
