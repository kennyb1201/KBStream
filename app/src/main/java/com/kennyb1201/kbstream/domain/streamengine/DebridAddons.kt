package com.kennyb1201.kbstream.domain.streamengine

/**
 * The addons whose streams are debrid-served by construction.
 *
 * A debrid-first addon does not serve bytes: it hands over a torrent infoHash and
 * expects the viewer's own account to resolve it. That makes its entries
 * debrid-served in the only sense that matters to the ranker - the file will
 * come off a CDN the viewer already pays for - while leaving no debrid host in
 * the URL and no completion tag in the text, because the resolution has not
 * happened yet. Both of [StreamRanker]'s URL-based signals therefore stay silent,
 * the entry is scored on its labels alone, and it loses to a finicky hoster link
 * with a better-looking one (the reported case: AIOStreams 193 under
 * Flix-Streams 195).
 *
 * The list is deliberately small and deliberate: an addon goes in when it is
 * VERIFIED to be debrid-first, never because its name sounds like it. A wrong
 * entry here promotes links that may not resolve at all, which is worse than the
 * mis-ordering it was meant to fix.
 *
 * Every entry is one of the debrid-first searchers - an addon whose whole output
 * is torrent hashes (or its own redirect to one) for the viewer's own account to
 * serve. Torrentio-style addons are NOT listed because their debrid instances
 * hand back resolved links that name the service themselves, so the URL rule
 * already covers them, and the many "debrid wrapper" manifests vary per instance
 * and are not verified.
 *
 * The list grew from AIOStreams alone (the reported addon) to the four other
 * searchers people actually run. Nothing is installed or bundled by this: it is
 * a set of names the RANKER compares a stream's addon against, so a wrong entry
 * can only re-order a list - and only among rows that already play, because
 * playability is its own tier above this one (see [StreamRanker.rank]).
 *
 * Matching is on the normalized name (see
 * [SourceAddonPreference.normalize]), which is what the caller can supply: the
 * resolve path carries each stream's addon as the name the picker shows, and an
 * addon's manifest id and its display name normalize to the same key only when
 * they are the same word - "AIOStreams" and "aiostreams" do. A decorated display
 * name ("AIOStreams | ElfHosted") does not match, which is the safe way to be
 * wrong: it falls back to exactly today's behaviour.
 */
internal object DebridAddons {

    /**
     * Addon ids/names that are debrid-first, in the spelling their manifest uses.
     *
     * Normalization makes the case and punctuation of each entry irrelevant, so
     * one entry covers "AIOStreams", "aiostreams" and "AIO-Streams".
     */
    val KNOWN_DEBRID_ADDON_IDS: Set<String> = setOf(
        "aiostreams",
        "comet",
        "mediafusion",
        "peerflix",
        "jackettio"
    )

    /**
     * The same ids in the form [StreamRanker.rank] compares against:
     * normalized, ready for a plain set-membership test.
     *
     * One function so the ranker's `debridAddons` parameter and any future
     * consumer cannot disagree about how a known addon is spelled.
     */
    fun normalizedIds(): Set<String> =
        KNOWN_DEBRID_ADDON_IDS.mapTo(mutableSetOf()) { SourceAddonPreference.normalize(it) }

    /**
     * The set an install may hand the ranker, given whether it holds a debrid
     * account at all.
     *
     * Both halves are required. The add-on list alone would promote an add-on
     * that cannot serve anything (a debrid-first add-on with no account
     * configured resolves no infoHash at all), and the account alone says
     * nothing about which add-on's links reach it. Written once because two
     * readers ask the question: the source resolver that builds the picker's
     * order, and the player that re-ranks the list it was handed (see
     * MpvPlayerActivity) - a second spelling would let the two disagree about
     * what "debrid-served" means.
     */
    fun servedIds(hasAccount: Boolean): Set<String> =
        if (hasAccount) normalizedIds() else emptySet()

    /**
     * [servedIds] for this install, read from the device's own configuration.
     *
     * The pick rule asks the same question the ranker does - is this row served
     * by the viewer's own debrid account? - so it reads the same fact the same
     * way. A surface that has no ranker of its own (the two pickers, which are
     * handed an already-ranked list) uses this to hand [AutoplayPick.pick] the
     * set its ranker counterpart would have used. One reader, so a picker and
     * the background resolve cannot disagree about which add-ons are debrid.
     */
    fun forDevice(@Suppress("UNUSED_PARAMETER") context: android.content.Context): Set<String> {
        // Spec 2026-12-11, F2: the family, not this profile's TorBox key. A
        // picker that handed the ranker an empty set because the key lives
        // inside AIOStreams (or on another profile) ranked the debrid rows as
        // plain ones, which is the pick going back to HTTP with the debrid
        // add-on fully collected. The set only ever matches rows whose add-on
        // is the family, so an install without one is unaffected.
        return normalizedIds()
    }

    /**
     * Whether an installed add-on can be one that answers with debrid rows
     * (spec F2, 2026-12-10) - the OUTSTANDING-WAIT question only.
     *
     * Auto-play's short collection window is earned by a debrid-class first
     * answer, and a plain HTTP first answer may only take it while no
     * debrid-capable add-on is still out (see [AutoPlayQuality.goodEnoughHead]).
     * Asking that question by exact display-name match missed the installs
     * people actually run: a self-hosted AIOStreams can be called
     * "AIOStreams | ElfHosted", a second P2P config can be renamed, and a
     * manifest id can be an `aiostreams-…` variant. Any of those would read as
     * "not debrid", the HTTP row would close the collection, and the debrid row
     * would never be collected - the reported bug, one spelling further on.
     *
     * Matching is on the name's WORDS, not its exact spelling, so the decoration
     * a rename adds cannot hide the family: the whole name is normalized the way
     * the ranker normalizes names (`media-fusion` -> `mediafusion`), it counts
     * when it IS a family name or BEGINS with one (`aiostreams-elfhosted`,
     * `aiostreamselfhosted`), and it also counts when any of its separate words
     * IS one (`ElfHosted | AIOStreams`). [identities] is every name the install
     * holds for one add-on - manifest id, manifest name, custom name - so a
     * rename cannot lose the family the manifest still declares.
     *
     * Deliberately NOT the ranker's debrid tier. This only decides whether a
     * press keeps listening; it never promotes a row (see
     * [StreamRanker.isDebridBackedByAddon], which keeps the exact-name rule).
     * The cost of being wrong here is a longer wait, never a wrong pick.
     */
    fun isDebridCapable(vararg identities: String?): Boolean =
        identities.any { identity ->
            if (identity.isNullOrBlank()) return@any false
            // The whole name, with its punctuation gone: "media-fusion" keys to
            // "mediafusion", and "aiostreams-elfhosted" to a name that BEGINS
            // with the family. This is the same spelling [normalizedIds] holds.
            val key = SourceAddonPreference.normalize(identity)
            if (key in FAMILY_TOKENS) return@any true
            if (FAMILY_TOKENS.any { family -> key.startsWith(family) }) return@any true
            // AIOSInstant is the P2P hash feeder that sits beside AIOStreams on
            // the reported install. It matched nothing before - `aiosinstant`
            // neither equals nor starts with `aiostreams` - so its rows were the
            // ones a paste called `addon=http` even when the row was a hash the
            // viewer's TorBox served (6918, R2/R6). The `aios` prefix names it
            // without touching the AIOStreams spelling.
            if (key.startsWith(ASIDE_TOKEN)) return@any true
            // ... and the words the decoration leaves: "ElfHosted | AIOStreams"
            // does not start with the family, but one of its tokens is it.
            val tokens = identity
                .lowercase()
                .split(TOKEN_BOUNDARY)
                .filter { it.isNotEmpty() }
            tokens.any { it in FAMILY_TOKENS }
        }

    /**
     * The one word a report uses for an add-on's family (6918, F5/R6).
     *
     * A paste must not call a hash row `addon=http`: the row only plays through
     * the viewer's TorBox, so "http" describes a helper the row never uses. The
     * words are the ones the spec names - `aiostreams`, `aios-instant`, `comet`,
     * any other family add-on, `http` for a plain hoster add-on, and `unknown`
     * when the add-on is not known at all (never a stream label: that is how the
     * memory keys filled with display names, see F5).
     */
    fun familyWord(identity: String?): String {
        if (identity.isNullOrBlank()) return "unknown"
        val key = SourceAddonPreference.normalize(identity)
        return when {
            key.startsWith("aiostreams") -> "aiostreams"
            key.startsWith(ASIDE_TOKEN) -> "aios-instant"
            key.startsWith("comet") -> "comet"
            isDebridCapable(identity) -> "debrid-family"
            else -> "http"
        }
    }

    /** The family names in the spelling [isDebridCapable] compares against. */
    private val FAMILY_TOKENS: Set<String> = normalizedIds()

    /**
     * The prefix AIOSInstant is spelled with, as `aios-instant` or `aiosinstant`.
     *
     * Kept separate from [FAMILY_TOKENS] on purpose: the wait and the report
     * name this add-on, but it is not AIOStreams itself, so a rule that asks for
     * the primary add-on by name does not get this one for free.
     */
    private const val ASIDE_TOKEN = "aios"

    /** Where one identity's words begin and end: everything not a letter or digit. */
    private val TOKEN_BOUNDARY = Regex("[^a-z0-9]+")
}
