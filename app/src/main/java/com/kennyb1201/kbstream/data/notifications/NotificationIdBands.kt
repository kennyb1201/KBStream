package com.kennyb1201.kbstream.data.notifications

/**
 * The notification id space, in bands.
 *
 * Every alert this app posts shares one `NotificationManager` namespace, and an
 * id collision is not cosmetic: the later post REPLACES the earlier one, so a
 * reminder can eat a "new episode" alert and the surviving notification's tap
 * opens the wrong target.
 *
 * The three rule files already documented the split - episodes low, live
 * reminders next, game reminders next - and each masked its own hash into its own
 * band. What none of them covered was the app's OWN fixed ids: the
 * install-complete alert shipped as `4001`, which is inside the episode band
 * (0..0x1FFFFFFF) because a show's id there is a raw 29-bit hash. A show whose
 * key hashes to 4001 would have posted over "KBStream updated", and the update
 * alert would have posted over that show's episode alert - exactly the failure
 * the bands exist to prevent.
 *
 * So the bands live here, one file, and every kind of alert goes through
 * [inBand]: a rule file masks its key hash, a fixed app alert masks its own small
 * number. [bandOf] reads an id back, which is what lets a test prove two kinds
 * can never meet.
 *
 * Pure and Compose-free, so the disjointness is unit tested rather than
 * discovered on the television.
 */
internal object NotificationIdBands {

    /** The 29 bits an id may use for its key; the top three are the band. */
    const val MASK = 0x1FFFFFFF

    /** New-episode alerts: one per show, replaced when a newer episode lands. */
    const val EPISODE = 0x00000000

    /** Live-TV program reminders: one per channel + program start. */
    const val LIVE_REMINDER = 0x20000000

    /** "Your team plays soon" alerts: one per game. */
    const val SPORTS_GAME = 0x40000000

    /**
     * The app's own alerts, whose ids are fixed rather than hashed.
     *
     * A new band rather than a high episode-band number, because a fixed id has
     * no hash to keep it away from a show's: 4001 was a show's id space, and the
     * next fixed alert added beside it would have collided eventually.
     */
    const val APP = 0x60000000

    /** [hash]'s low 29 bits, filed under [band]. */
    fun inBand(band: Int, hash: Int): Int = band or (hash and MASK)

    /** A fixed id of the app's own, filed under [APP]. */
    fun app(id: Int): Int = inBand(APP, id)

    /** Which band [id] belongs to - the top three bits, the rest is the key. */
    fun bandOf(id: Int): Int = id and MASK.inv()
}
