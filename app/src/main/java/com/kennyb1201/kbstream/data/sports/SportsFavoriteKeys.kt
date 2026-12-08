package com.kennyb1201.kbstream.data.sports

/**
 * The one rewrite a favourites store needs: keys written before they were
 * league-scoped, re-expressed against the slate the hub just loaded.
 *
 * The keys used to be the team's bare ESPN id (see
 * [SportsTeam.bareFavoriteKey]). That is unique within a league and nowhere
 * else, so a viewer who followed the NBA's Lakers also had the NFL's Raiders
 * starred, and a game nobody followed climbed the slate - which is the bug this
 * exists to clean up after. [SportsTeam.favoriteKey] is scoped now, and every
 * read matches the scoped form, so a store still holding a bare id would simply
 * stop matching: the viewer's teams would go quiet rather than follow them onto
 * the new format.
 *
 * [migrate] is the adoption, and it is deliberately a rewrite against the
 * LOADED SLATE rather than a format rule: only the feed knows which league an
 * id belongs to. A key that names EXACTLY ONE side on the slate migrates to that
 * side's scoped key. A key that names nothing, or that names a side in more than
 * one league (two leagues both publish id 13, and both are on today), is handed
 * back untouched - so a team that is not playing today is not lost, and an
 * ambiguous key is not guessed at: the rewrite runs on every refresh, and the
 * key migrates the first time its team appears ALONE.
 *
 * Expanding an ambiguous key instead would star a team the viewer never picked
 * (audit finding 15, 2026-12-01), and a wrong scoped key once written is
 * indistinguishable from a real follow - nothing can ever remove it. Deferral
 * costs at most a day of a star and is self-healing, so it is the rule.
 *
 * Pure, and a file of its own for the reason the hub's other rules are: the
 * interesting cases are all of the "an id that means three different teams"
 * shape a unit test can pin exactly, with no TV and no ESPN payload. See
 * [SportsFavoriteKeysTest].
 */
internal object SportsFavoriteKeys {

    /**
     * [stored] with every legacy key replaced by the league-scoped key of the
     * one side of [games] it names; keys that already name a side, keys that
     * name none, and keys that name a side in MORE THAN ONE league, are kept
     * exactly as they are.
     *
     * The size of the expansion is what decides, and it is the size of a SET of
     * scoped keys: one team appearing twice on the slate (home in one game, away
     * in another) expands to a single key and migrates, while two different
     * teams sharing a bare id defer. Per key, not per store - one deferred key
     * does not stop its siblings from migrating in the same pass.
     *
     * Returns [stored] ITSELF when nothing had to move, so the caller can use
     * an identity comparison to know whether a write is worth doing - the
     * ordinary case is a store that was migrated on a previous run, and a store
     * whose only keys deferred costs a comparison and no write on every refresh
     * (which is what makes deferral a retry loop rather than a loss).
     */
    fun migrate(stored: Set<String>, games: List<SportsGame>): Set<String> {
        if (stored.isEmpty() || games.isEmpty()) return stored

        val sides = games.flatMap { game -> listOf(game.away, game.home) }
        // The scoped keys actually on the slate, so an already-migrated store
        // is recognised without having to parse the key format back apart.
        val onSlate = sides.mapTo(HashSet()) { side -> side.favoriteKey }
        // Every side a legacy key could mean, by the bare key it was stored
        // under. Linked so the expansion keeps the feed's own order.
        val byBareKey = HashMap<String, MutableSet<String>>()
        sides.forEach { side ->
            byBareKey.getOrPut(side.bareFavoriteKey) { LinkedHashSet() } += side.favoriteKey
        }

        var rewrote = false
        val migrated = LinkedHashSet<String>(stored.size)
        stored.forEach { key ->
            if (key in onSlate) {
                migrated += key
                return@forEach
            }
            val expansion = byBareKey[key]
            when {
                // Names nothing on the slate: untouched, so it can migrate the
                // first time its team plays.
                expansion.isNullOrEmpty() -> migrated += key
                // Names exactly one side: the unambiguous adoption.
                expansion.size == 1 -> {
                    migrated += expansion
                    if (key !in expansion) rewrote = true
                }
                // Names a side in more than one league: DEFER, on purpose, and
                // without setting `rewrote` - the bare key stays in the store and
                // migrates on a later refresh, when only one candidate is on the
                // slate. Expanding it would follow a team the viewer never picked,
                // and a wrong scoped key is indistinguishable from a real follow,
                // so the mistake could never be undone (audit finding 15,
                // 2026-12-01).
                else -> migrated += key
            }
        }
        return if (rewrote) migrated else stored
    }
}
