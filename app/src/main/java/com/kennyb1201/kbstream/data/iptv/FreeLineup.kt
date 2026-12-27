package com.kennyb1201.kbstream.data.iptv

import com.kennyb1201.kbstream.BuildConfig
import java.util.Locale

/**
 * The free lineup a profile with no playlist can start from.
 *
 * iptv-org publishes, in the public domain (Unlicense), the streams broadcasters
 * themselves put online - national news, local affiliates, FAST channels - with
 * an automated tester keeping the list clean. Its endpoints are stable GitHub
 * Pages URLs, so they are constants here like any other API base: nothing is
 * hosted by KBStream, and the app only links the streams those broadcasters
 * publish. If iptv-org ever re-schemes, an app update re-points these two URLs.
 *
 * It installs as an ORDINARY EXTRA SOURCE, never as the primary playlist: the
 * extras already merge with namespaced channel ids (exactly as a second provider
 * playlist does), so the free channels sit alongside anything the viewer adds
 * later and no id can collide with theirs.
 *
 * What it is NOT is a replacement for a real playlist. Cable and RSN games stay
 * "not in your playlist" on this lineup, and that is correct: the country list
 * carries free broadcasters, not the regional sports networks a local game
 * lives on.
 *
 * The install and removal rules are pure string functions on purpose - both
 * prefs are single newline/semicolon-separated strings, and the whole point of
 * this type is that installing writes BOTH in one edit and removing takes both
 * back out, with no half-installed state in between.
 */
object FreeLineup {

    /** The full US list: affiliates, national news, FAST, free sports. */
    const val PLAYLIST_URL = "https://iptv-org.github.io/iptv/countries/us.m3u"

    /**
     * The US guide the playlist itself declares, keyed by the same `tvg-id`s it
     * carries. `us.m3u`'s own `x-tvg-url` header names it, so this address
     * comes from the source rather than from a search result: community-hosted
     * (kanya.io), gzipped, and verified live 2026-10-24. The importer already
     * sniffs the gzip magic bytes (see `IptvHttpClient`) and prunes imported
     * programs to the channels the lineup knows, so what reaches the database
     * stays proportional to this lineup.
     *
     * A re-point starts HERE: fetch the playlist and read its `url-tvg` header.
     */
    const val EPG_URL = "https://epg.kanya.io/us/guide.xml.gz"

    /**
     * The guide address earlier builds installed, which iptv-org no longer
     * serves (every guide path on that host is a 404). Named rather than
     * forgotten because installs in the field still carry the line: it counts
     * as the lineup's own entry everywhere ([remove], [install], the repair),
     * so a bare re-point cannot orphan it into a URL that is fetched, 404s, and
     * can never be removed.
     */
    const val LEGACY_EPG_URL = "https://iptv-org.github.io/epg/guides/all.xml"

    /**
     * The US LOCAL stations guide, installed beside [EPG_URL] rather than as
     * the primary one.
     *
     * kanya answers the national feeds a `us.m3u` `tvg-id` names, and nothing
     * for a local affiliate - on 2026-10-25 every local sampled (ABC KERO-TV,
     * KGTV, KGUN-TV, KITV ...; CBS KMTV-TV, KUTV ...) read "No program data"
     * after a kanya-only import. This file carries them, keyed by callsign
     * (`WFTV-DT.us_locals1`).
     *
     * Provenance, stated because it differs from [EPG_URL]: this address is NOT
     * in `us.m3u`'s header. It comes from a public free-EPG listing
     * (free-codecs.com, "Free EPG URLs", 2026-10-07), and was verified live by
     * downloading it on 2026-10-25 (channels `WFTV-DT.us_locals1`,
     * `WTVQ-DT.us_locals1`, `WDIO-DT.us_locals1`, with programmes dated
     * 20261024-20261025). It is community-hosted and tens of MB; if epgshare01
     * ever re-schemes, an app update re-points THIS constant, exactly as with
     * the other two. Nothing here is hosted by KBStream.
     */
    const val LOCALS_EPG_URL =
        "https://epgshare01.online/epgshare01/epg_ripper_US_LOCALS1.xml.gz"

    /**
     * The PLUTO TV guide, the first of the four FAST platform guides.
     *
     * kanya is a broadcast/cable guide and the locals file carries affiliates,
     * so neither answers a FAST channel: after kanya + locals the blanks left on
     * the field device were FAST (screenshots 2026-10-25 12:38, phone), and
     * `us.m3u` carries 214 Pluto streams - the largest FAST block by far.
     *
     * Provenance, stated because it is not `us.m3u`'s header either: this
     * address comes from the same public free-EPG listing as the locals guide
     * (free-codecs.com, "Free EPG URLs", 2026-10-07), published by i.mjh.nz,
     * which turns each platform's own schedule into a guide file and keeps it
     * updated. Verified live 2026-10-25: gzipped XMLTV, 430 channels, 8754
     * programmes dated 20261025-20261026, and 172 of the playlist's 214 Pluto
     * channels match it by display name. Community-hosted; nothing here is
     * hosted by KBStream, and a re-scheme is an app update that re-points THIS
     * constant.
     */
    const val PLUTO_EPG_URL = "https://i.mjh.nz/PlutoTV/us.xml.gz"

    /**
     * The SAMSUNG TV PLUS guide (US feed) - verified live 2026-10-25 (588
     * channels, programmes dated 20261025, 30 of the playlist's 56 Samsung
     * streams matched by name).
     *
     * The US feed only. Most raw `samsung` hits in `us.m3u` are the non-US
     * variants (`samsungau`, `samsunguk`, `samsungnz`, `samsungse`) that the
     * US-only filter drops, so those stay blank and that is not a miss.
     */
    const val SAMSUNG_EPG_URL = "https://i.mjh.nz/SamsungTVPlus/us.xml.gz"

    /**
     * The PLEX guide (US feed) - verified live 2026-10-25 (696 channels, 45420
     * programmes dated 20261024-20261026, 4 of the playlist's 12 Plex streams
     * matched by name; the file covers the whole Plex lineup, of which this
     * playlist carries a dozen).
     */
    const val PLEX_EPG_URL = "https://i.mjh.nz/Plex/us.xml.gz"

    /**
     * The ROKU guide - the one feed of the four with field proof behind it.
     *
     * Kenny added this exact address by hand on 2026-10-25 13:03 and an IMPORT
     * GUIDE filled `MidsomerMurders.us@SD` (`all3media-midsomer-1-us.roku.wurl.tv`),
     * a single-brand FAST channel kanya does not carry, by display-name
     * matching - so the mechanism needs no matcher change. It carries The Roku
     * Channel lineup, not standalone Roku developer channels (American Horrors
     * stayed blank under the same import, which is the platform's own gap, not
     * this feed's). Verified live 2026-10-25: 728 channels, 67122 programmes,
     * 9 of the playlist's 14 Roku streams matched by name.
     *
     * LAST of the four because it is the line a viewer is most likely to have
     * pasted by hand already, and a hand-added line is never moved - see
     * [install] and [fastGuideDecision].
     */
    const val ROKU_EPG_URL = "https://i.mjh.nz/Roku/all.xml.gz"

    /** The display name the lineup's channels are grouped under. */
    const val NAME = "Free TV"

    /**
     * The Xumo adapter's per-profile install flag.
     *
     * Lives here, beside the URLs, because BOTH surfaces need it: the guide
     * screen's source list and the Sports hub's own EPG lookup each build the
     * source set from prefs, and a second copy of this literal would let one of
     * them silently stop seeing the adapter.
     */
    const val XUMO_EPG_APPLIED_KEY = "free_tv_xumo_epg_applied"

    /** The extras entry as stored: `<url>|<display name>`. */
    val ENTRY: String = "$PLAYLIST_URL|$NAME"

    /**
     * The label the setup form shows for an installed lineup.
     *
     * "(built-in)" is the honest word: these channels are not the viewer's
     * provider, and the row has to be distinguishable from a source they typed
     * in themselves.
     */
    val INSTALLED_LABEL: String get() = IptvText.freeTvInstalled()

    /**
     * Whether this build may OFFER the built-in lineup.
     *
     * The Play build may not. Reviewers read a listing that says KBStream hosts
     * nothing, and a one-press built-in directory of third-party broadcaster
     * streams reads as bundling content rather than bringing your own source.
     * The decision is recorded in `docs/play_listing.md` (2026-12-11); sideload
     * builds are unchanged.
     *
     * The gate covers the OFFER, not the lineup. A profile that already has it
     * (an install carried over from a sideload build, or the same URL typed by
     * hand) keeps it as an ordinary extra source: it loads, plays and removes
     * like any user playlist, and nothing here deletes it.
     */
    val builtInOfferAllowed: Boolean get() = !BuildConfig.PLAY_BUILD

    /**
     * The label an installed lineup shows.
     *
     * "(built-in)" only where this build can offer it: on a Play build the
     * lineup the profile carries is the viewer's own source, and calling it
     * built-in would claim an offer this build does not make.
     */
    val installedLabel: String get() = if (builtInOfferAllowed) INSTALLED_LABEL else IptvText.freeTvName()

    /**
     * The country an entry's `tvg-id` names, lowercased, or null when the id
     * does not carry one.
     *
     * iptv-org spells a channel's id as `<name>.<country>@<feed>`
     * (`ABC.us@WFTV`, `TNTInternational.ru@SD`), so the country is the
     * two-letter segment of the part before the `@` - the feed half is a
     * callsign, `SD`/`HD` or a regional marker and is never a country, and a
     * regional tail can follow the country inside that part (`abc.us.west`).
     *
     * Null is "unknown", not "not US": an id with no dot, an empty tail, or no
     * id at all says nothing about where a channel is from.
     */
    fun countryOf(tvgId: String?): String? {
        val id = tvgId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val withoutFeed = id.substringBefore('@')
        // The country is a TWO-LETTER segment and it is not always the last one:
        // a regional tail after it (`abc.us.west`, `abc.us.2`) used to answer
        // "west" and drop a US channel as positively foreign - the one outcome
        // this rule promises never to cause (spec audit 2026-11-18, Live TV
        // L2). Walk back to the nearest two-letter segment, and treat a
        // quality/size token as a tail rather than a country.
        return withoutFeed.split('.')
            .asReversed()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .firstOrNull { segment ->
                segment.length == 2 &&
                    segment.all { it in 'a'..'z' || it in 'A'..'Z' } &&
                    segment.lowercase(Locale.US) !in NON_COUNTRY_SEGMENTS
            }
            ?.lowercase(Locale.US)
    }

    /**
     * Two-letter segments that name a quality or a band, never a country:
     * `Channel.us.hd` is a US channel, not a channel from "HD".
     */
    private val NON_COUNTRY_SEGMENTS = setOf("hd", "sd", "fhd", "uhd")

    /**
     * Whether one parsed entry belongs in the built-in lineup - "just US
     * stuff", by the country in its `tvg-id`.
     *
     * `us.m3u` is not cleanly US: it carries a handful of international feeds
     * (LBC International `.lb`, Star Channel International `.gr`, TNT
     * International `.ru`) beside the US entries. The lineup's promise is US
     * CHANNELS, which is a country question and never a language one - a US
     * channel broadcasting in French or Spanish (`3ABNFrench.us@SD`) stays.
     *
     * The rule is positive evidence only: a 2-letter code other than `us` drops
     * the entry, and anything unprovable - no `tvg-id`, no dot, an empty tail -
     * is KEPT. Losing a real US affiliate because its provider left the id
     * malformed costs the viewer a channel; keeping an unidentifiable foreign
     * one costs a row they can hide.
     */
    fun isUsChannel(channel: IptvChannel): Boolean {
        val country = countryOf(channel.tvgId) ?: return true
        return country == "us"
    }

    /** True when either the playlist or the EPG half of the install is present. */
    fun isInstalled(extraPlaylistUrls: String): Boolean =
        entries(extraPlaylistUrls).any(::isFreeLineupEntry)

    /**
     * Whether ONE stored extras entry is the free lineup's playlist.
     *
     * Public because the source list in Playlist Setup has to leave this entry
     * out of its rows: the free lineup is administered by its own block (install
     * state, and a Remove that takes the guide entry with it), and showing it
     * twice - once there and once as an ordinary extra - would give the viewer
     * two Remove buttons that behave differently.
     */
    fun isFreeLineupEntry(entry: String): Boolean =
        urlOf(entry).equals(PLAYLIST_URL, ignoreCase = true)

    /**
     * Whether ONE stored extra-EPG entry belongs to the free lineup.
     *
     * True for the living address, the locals one, the four FAST platform
     * guides and the legacy one, so every path that detects, strips or
     * deduplicates the lineup's guides treats an install from any build as this
     * lineup's entry - which is what makes [remove] complete on a not-yet-repaired
     * install, and what takes every guide back out with the playlist they exist
     * for.
     *
     * The locals rule follows [remove]'s existing precedent: a kanya line the
     * viewer typed by hand is removed with the lineup too. The FAST lines follow
     * it as well - a Pluto feed left behind after Free TV is removed is a guide
     * the importer would keep downloading for a lineup that is gone, which is
     * the dead weight this removes for the other two. A viewer who wants a FAST
     * guide for another playlist after removing Free TV re-adds it in one paste;
     * that is the documented tradeoff, not a bug.
     */
    fun isFreeLineupEpgEntry(entry: String): Boolean {
        val url = entry.trim()
        return url.equals(EPG_URL, ignoreCase = true) ||
            url.equals(LOCALS_EPG_URL, ignoreCase = true) ||
            url.equals(LEGACY_EPG_URL, ignoreCase = true) ||
            FAST_GUIDES.any { url.equals(it, ignoreCase = true) }
    }

    /**
     * Both prefs after installing, ready for ONE `SharedPreferences` edit.
     *
     * Idempotent PER LINE, not per install: an entry that is already there is
     * left exactly as written (a viewer who renamed it keeps their name), and
     * each guide line is appended only when that line is missing. So a field
     * holding kanya + locals + Roku but not Pluto, Samsung and Plex gains ONLY
     * those three, appended at the end in canonical order; one holding all six
     * is returned untouched - including a viewer who pasted a FAST guide first,
     * whose order is not rewritten into the canonical one (and whose line is not
     * moved).
     *
     * A lone dead legacy line is still repaired in place ([repairEpgEntry]) and
     * then counted as kanya, so an older install is brought forward and gains
     * the rest in the same tap.
     */
    fun install(
        extraPlaylistUrls: String,
        extraEpgUrls: String
    ): Pair<String, String> {
        val playlists = if (isInstalled(extraPlaylistUrls)) {
            extraPlaylistUrls
        } else {
            append(extraPlaylistUrls, ENTRY)
        }
        val repaired = repairEpgEntry(playlists, extraEpgUrls) ?: extraEpgUrls
        // Kanya, locals, then the FAST platforms. Order is load-bearing: guide
        // sources are read primary first and each channel keeps the FIRST source
        // that resolves it, so kanya must stay ahead of locals and both ahead of
        // the FAST feeds - each later source only ADDS what the earlier ones
        // cannot answer. Within FAST, Pluto (the largest block) comes first and
        // Roku last, because Roku is the line most likely to have been pasted
        // by hand already.
        val guides = INSTALLED_GUIDES.fold(repaired) { blob, url ->
            if (hasGuide(blob, url)) blob else append(blob, url)
        }
        return playlists to guides
    }

    /** What [localsGuideDecision] decided for one profile entry. */
    internal sealed interface LocalsGuideDecision {
        /** Leave both prefs alone: already applied, or Free TV is not installed. */
        data object Skip : LocalsGuideDecision

        /** The line is already in the field: record it, write nothing. */
        data object RecordOnly : LocalsGuideDecision

        /** Write this blob (the line appended), then record it. */
        data class Append(val extraEpgUrls: String) : LocalsGuideDecision
    }

    /** What [fastGuideDecision] decided for one profile entry. */
    internal sealed interface FastGuideDecision {
        /** Leave both prefs alone: already applied, or Free TV is not installed. */
        data object Skip : FastGuideDecision

        /** Every FAST line is already in the field: record it, write nothing. */
        data object RecordOnly : FastGuideDecision

        /** Write this blob (the missing lines appended), then record it. */
        data class Append(val extraEpgUrls: String) : FastGuideDecision
    }

    /**
     * The one-time FAST-platform-guides migration's decision for one profile
     * entry - [localsGuideDecision]'s shape, over the four FAST lines as a set.
     *
     *  - already applied -> [FastGuideDecision.Skip], which is what keeps a line
     *    the viewer deleted from coming back;
     *  - Free TV not installed -> [FastGuideDecision.Skip], so a profile with its
     *    own playlist (Profile 1, which never ran Free TV) is untouched;
     *  - all four lines present (pasted by hand, as Kenny's guest profile had
     *    Roku) -> [FastGuideDecision.RecordOnly], never a duplicate or a move;
     *  - otherwise -> [FastGuideDecision.Append] with ONLY the missing lines,
     *    appended in canonical order, existing lines unmoved.
     *
     * The "guide import in progress" guard is the caller's: it is transient
     * state, and the flag must stay unset so the next entry retries.
     *
     * Adding the lines imports NOTHING: the FAST channels fill on the next
     * IMPORT GUIDE, the next background refresh, or the companion freshness
     * spec's opt-in trigger. This is the same gap the locals migration has.
     */
    internal fun fastGuideDecision(
        extraPlaylistUrls: String,
        extraEpgUrls: String,
        alreadyApplied: Boolean
    ): FastGuideDecision = when {
        alreadyApplied -> FastGuideDecision.Skip
        !isInstalled(extraPlaylistUrls) -> FastGuideDecision.Skip
        FAST_GUIDES.all { hasGuide(extraEpgUrls, it) } -> FastGuideDecision.RecordOnly
        else -> FastGuideDecision.Append(
            FAST_GUIDES.fold(extraEpgUrls) { blob, url ->
                if (hasGuide(blob, url)) blob else append(blob, url)
            }
        )
    }

    /**
     * The one-time locals-guide migration's decision for one profile entry.
     *
     * Pure on purpose, so every branch of the spec is testable off-device:
     *
     *  - already applied -> [LocalsGuideDecision.Skip], which is what keeps a
     *    line the viewer deleted from coming back;
     *  - Free TV not installed -> [LocalsGuideDecision.Skip], so a profile with
     *    its own playlist is untouched;
     *  - the line is already there (pasted by hand, as the field report did) ->
     *    [LocalsGuideDecision.RecordOnly], never a duplicate or a move;
     *  - otherwise -> [LocalsGuideDecision.Append].
     *
     * The "guide import in progress" guard is the caller's: it is transient
     * state, and the flag must stay unset so the next entry retries.
     *
     * Adding the line imports NOTHING: the locals stay empty until a guide
     * import (or the next background refresh) re-reads the source list.
     */
    internal fun localsGuideDecision(
        extraPlaylistUrls: String,
        extraEpgUrls: String,
        alreadyApplied: Boolean
    ): LocalsGuideDecision = when {
        alreadyApplied -> LocalsGuideDecision.Skip
        !isInstalled(extraPlaylistUrls) -> LocalsGuideDecision.Skip
        hasGuide(extraEpgUrls, LOCALS_EPG_URL) -> LocalsGuideDecision.RecordOnly
        else -> LocalsGuideDecision.Append(append(extraEpgUrls, LOCALS_EPG_URL))
    }

    /**
     * Whether this profile should register the Xumo guide adapter.
     *
     * The adapter is the one installed guide that is NOT a line in the Extra
     * EPG field: there is nothing to paste, rename or delete, so there is no
     * text to reconcile and no [Append]/[RecordOnly] distinction to draw. The
     * decision is therefore just the two facts the other migrations share -
     * Free TV is installed, and this profile has not been offered it yet - and
     * applying it twice writes one source, because the second application sees
     * `alreadyApplied` and stops.
     *
     * "No line" is also why removal needs no special case: [remove] cannot take
     * the adapter out by deleting text, so the caller clears the flag and the
     * adapter's rows instead (see `IptvRepository.forgetGuideSource`).
     */
    internal fun shouldInstallXumoGuide(
        extraPlaylistUrls: String,
        alreadyApplied: Boolean
    ): Boolean = !alreadyApplied && isInstalled(extraPlaylistUrls)

    /**
     * The extra-EPG blob with the legacy guide line swapped for [EPG_URL], or
     * null when there is nothing to swap.
     *
     * The pairing is the fingerprint: a legacy line is only replaced when the
     * free PLAYLIST entry is installed. Standing alone it may be a viewer's own
     * manual entry, and this repair does not edit what it cannot attribute. The
     * swap is idempotent and touches no other line.
     */
    fun repairEpgEntry(extraPlaylistUrls: String, extraEpgUrls: String): String? {
        if (!isInstalled(extraPlaylistUrls)) return null
        val entries = entries(extraEpgUrls)
        if (entries.none { it.equals(LEGACY_EPG_URL, ignoreCase = true) }) return null
        // Only the lineup's own lines are rewritten, and only once: an install
        // that somehow carries both addresses keeps one, at the position the
        // first of them occupied. Every other line is passed through as typed.
        var seen = false
        val rewritten = entries.mapNotNull { entry ->
            when {
                entry.equals(LEGACY_EPG_URL, ignoreCase = true) -> {
                    if (seen) null else EPG_URL.also { seen = true }
                }
                entry.equals(EPG_URL, ignoreCase = true) -> {
                    if (seen) null else entry.also { seen = true }
                }
                else -> entry
            }
        }
        return rewritten.joinToString(separatorOf(extraEpgUrls).toString())
    }

    /**
     * Batch C4: what a Free TV install is missing (or what stale managed state
     * remains when the lineup itself is gone). Used to offer repair instead of
     * silently orphaning managed guide lines or the Xumo flag.
     */
    data class RepairPlan(
        val installed: Boolean,
        val needsRepair: Boolean,
        val missingGuides: List<String>,
        val needsXumo: Boolean,
        val orphaned: Boolean
    )

    fun repairPlan(
        extraPlaylistUrls: String,
        extraEpgUrls: String,
        xumoApplied: Boolean
    ): RepairPlan {
        if (!isInstalled(extraPlaylistUrls)) {
            val orphaned = entries(extraEpgUrls).any(::isFreeLineupEpgEntry) || xumoApplied
            return RepairPlan(
                installed = false,
                needsRepair = orphaned,
                missingGuides = emptyList(),
                needsXumo = false,
                orphaned = orphaned
            )
        }
        val hasLegacy = hasGuide(extraEpgUrls, LEGACY_EPG_URL)
        val missing = INSTALLED_GUIDES.filterNot { url ->
            if (url == EPG_URL && hasLegacy) true else hasGuide(extraEpgUrls, url)
        }
        val needsXumo = !xumoApplied
        return RepairPlan(
            installed = true,
            needsRepair = missing.isNotEmpty() || needsXumo,
            missingGuides = missing,
            needsXumo = needsXumo,
            orphaned = false
        )
    }

    /**
     * Both prefs after removal.
     *
     * Removes the playlist entry AND every guide entry together (kanya, the
     * locals file, the four FAST platform guides, plus a not-yet-repaired legacy
     * line) - a guide for a lineup that is no longer in the sources is dead
     * weight the importer would keep downloading, and a multi-MB FAST feed is a
     * lot of weight. Everything else the viewer configured is kept.
     */
    fun remove(
        extraPlaylistUrls: String,
        extraEpgUrls: String
    ): Pair<String, String> {
        val playlists = entries(extraPlaylistUrls)
            .filterNot(::isFreeLineupEntry)
            .joinToString("\n")
        val guides = entries(extraEpgUrls)
            .filterNot(::isFreeLineupEpgEntry)
            .joinToString("\n")
        return playlists to guides
    }

    /** Whether one exact guide URL is among the extra-EPG lines. */
    private fun hasGuide(extraEpgUrls: String, url: String): Boolean =
        entries(extraEpgUrls).any { it.equals(url, ignoreCase = true) }

    /**
     * The FAST platform guides, in canonical order: largest block first, Roku
     * last. One list, so [install], [fastGuideDecision] and
     * [isFreeLineupEpgEntry] cannot drift apart about which lines the lineup
     * owns.
     */
    private val FAST_GUIDES =
        listOf(PLUTO_EPG_URL, SAMSUNG_EPG_URL, PLEX_EPG_URL, ROKU_EPG_URL)

    /** The guides an install writes, in the order they must be read in. */
    private val INSTALLED_GUIDES = listOf(EPG_URL, LOCALS_EPG_URL) + FAST_GUIDES

    /**
     * Appends one entry, keeping the separator the field already uses: both
     * ';' and newlines are accepted on read (see IptvViewModel), and rewriting a
     * viewer's single-line field into a multi-line one for a one-tap install
     * would be a surprise in their own editor.
     */
    private fun append(raw: String, entry: String): String {
        val existing = raw.trim()
        if (existing.isEmpty()) return entry
        return existing + separatorOf(raw) + entry
    }

    /** The separator the field already uses: ';' or newlines are both read. */
    private fun separatorOf(raw: String): Char = when {
        raw.contains('\n') -> '\n'
        raw.contains(';') -> ';'
        else -> '\n'
    }

    private fun urlOf(entry: String): String =
        entry.substringBefore('|').trim().ifEmpty { entry.trim() }

    private fun entries(raw: String): List<String> =
        raw.split('\n', ';').map { it.trim() }.filter { it.isNotEmpty() }
}
