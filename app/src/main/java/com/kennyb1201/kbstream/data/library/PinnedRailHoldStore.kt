package com.kennyb1201.kbstream.data.library

import android.content.Context
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

/**
 * One card of a pinned rail as it is HELD: the five fields a Home tile draws.
 *
 * Its own model rather than [com.kennyb1201.kbstream.data.addon.MetaPreview]:
 * a held rail must be readable by a build that never fetched the list, so the
 * stored shape is a promise this app keeps, not a copy of a model that grows.
 */
@JsonClass(generateAdapter = true)
data class PinnedRailHoldCard(
    val id: String,
    val type: String,
    val name: String,
    val poster: String? = null,
    val releaseInfo: String? = null
)

/** The scope a hold is valid for: profile, kids ceiling and app language. */
data class PinnedHoldScope(
    val profileId: String?,
    val ceiling: Int?,
    val languageTag: String = "en"
) {
    val normalizedLanguage: String
        get() = languageTag.trim().lowercase().ifBlank { "en" }
}

/** One pinned list's last good rows, with the scope they were read for. */
@JsonClass(generateAdapter = true)
data class PinnedRailHold(
    val source: String,
    val id: String,
    val name: String,
    val mappedId: Long? = null,
    val savedAtMs: Long = 0L,
    val cards: List<PinnedRailHoldCard> = emptyList(),
    val profileId: String? = null,
    val ceiling: Int? = null,
    val languageTag: String? = null,
    /** Consecutive settled authoritative-empty answers for this hold. */
    val emptyAnswers: Int = 0
) {
    val key: String get() = libraryHomeRailKey(source, id)
}

/** What an authoritative-empty answer does to a held rail. */
internal enum class EmptyAnswerVerdict { KEEP_HOLD, DROP_HOLD }

/**
 * Two settled empty answers in a row clear the hold; one transient empty keeps
 * it (empty-feed guard philosophy, Batch B2).
 */
internal fun emptyAnswerVerdict(emptyAnswersSoFar: Int): EmptyAnswerVerdict =
    if (emptyAnswersSoFar + 1 >= PinnedRailHoldStore.EMPTY_ANSWERS_TO_DROP) {
        EmptyAnswerVerdict.DROP_HOLD
    } else {
        EmptyAnswerVerdict.KEEP_HOLD
    }

@JsonClass(generateAdapter = true)
internal data class PinnedRailHoldsBlob(
    val rails: List<PinnedRailHold> = emptyList()
)

/**
 * The last GOOD rail per pinned list (spec 2026-12-10, F3).
 *
 * Why Home needs a hold of its own: the stored `listRows` cache is the rows
 * cache, and it only answers a BingeCat read. The other sources have none, and
 * every one of them can answer empty/null once - a park, a backoff, a token
 * that rotated a second ago, a filter that emptied a good answer. When that
 * happened nothing held the rail, so the slot went blank for the session and
 * the next paste could only say the rail was absent.
 *
 * The rules this store keeps:
 *
 *  - written ONLY from a non-empty loaded rail, so an empty or failed read can
 *    never erase a hold;
 *  - keyed by pin and carried with the BingeCat MAPPING it was read for, so a
 *    token rotation/reconnect for the same mapped profile keeps the hold while
 *    a different mapping never inherits another account's rows;
 *  - bounded in both directions (rails and cards), so a corrupt or enormous
 *    write cannot grow the prefs file without a ceiling.
 */
object PinnedRailHoldStore {

    private const val PREFS = "kbstream_pinned_rail_holds"
    private const val KEY_BLOB = "holds_json"

    /** How many pinned rails can have a hold. */
    const val MAX_HOLDS = 32

    /** How many cards one hold keeps. */
    const val MAX_CARDS = 80

    /** Consecutive authoritative-empty answers that clear a hold. */
    const val EMPTY_ANSWERS_TO_DROP = 2

    private val adapter = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()
        .adapter(PinnedRailHoldsBlob::class.java)

    private val cacheLock = Any()

    /** prefs name -> (raw blob, parsed holds). Keyed by blob version. */
    private val parsedCache = HashMap<String, Pair<String, List<PinnedRailHold>>>()

    private fun prefsName(context: Context): String =
        ProfileStorage.prefsName(context, PREFS)

    private fun parseLocked(name: String, raw: String): List<PinnedRailHold> {
        parsedCache[name]?.let { (cachedRaw, cached) ->
            if (cachedRaw == raw) return cached
        }
        val parsed = runCatching { adapter.fromJson(raw) }.getOrNull()?.rails.orEmpty()
        parsedCache[name] = raw to parsed
        return parsed
    }

    /** Every hold this profile has, in stored order. Uses the blob-version cache. */
    fun holds(context: Context): List<PinnedRailHold> {
        val name = prefsName(context)
        val raw = prefs(context).getString(KEY_BLOB, null) ?: ""
        synchronized(cacheLock) {
            return parseLocked(name, raw)
        }
    }

    /** Batch D4: parse off the caller's thread when a miss needs decoding. */
    suspend fun holdsOffMain(context: Context): List<PinnedRailHold> =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            holds(context)
        }

    /** Held-first paint may not parse on Main: return only an already-cached answer. */
    fun holdsIfCached(context: Context): List<PinnedRailHold> {
        val name = prefsName(context)
        val raw = prefs(context).getString(KEY_BLOB, null) ?: ""
        synchronized(cacheLock) {
            val entry = parsedCache[name]
            return if (entry != null && entry.first == raw) entry.second else emptyList()
        }
    }

    /**
     * The hold for [pin], or null when there is none for THIS mapping.
     *
     * [mappedId] is the BingeCat mapping in force now. A hold read for a
     * different mapping is not served (and is not deleted here - the next write
     * for this pin replaces it, and [retain] drops it when the pin itself goes).
     * Both null is the unmapped case, which is its own answer.
     */
    fun held(
        context: Context,
        pin: LibraryHomeRailPin,
        mappedId: Long?,
        scope: PinnedHoldScope? = null
    ): PinnedRailHold? =
        holds(context).firstOrNull { hold -> matches(pin, hold, mappedId, scope) }

    /** Off-main held lookup for suspend callers. */
    suspend fun heldOffMain(
        context: Context,
        pin: LibraryHomeRailPin,
        mappedId: Long?,
        scope: PinnedHoldScope? = null
    ): PinnedRailHold? =
        holdsOffMain(context).firstOrNull { hold -> matches(pin, hold, mappedId, scope) }

    /**
     * Whether [hold] belongs to [pin] for the current BingeCat [mappedId].
     *
     * Only BingeCat pins carry a mapping identity. Every other source is keyed
     * by its pin key and profile alone, so a BingeCat outage or remap can never
     * invalidate another source's hold. Legacy non-BingeCat holds with a stored
     * mappedId still match; BingeCat holds still require their own mapping.
     */
    fun matches(
        pin: LibraryHomeRailPin,
        hold: PinnedRailHold,
        mappedId: Long?,
        scope: PinnedHoldScope? = null
    ): Boolean {
        if (hold.key != pin.key || hold.cards.isEmpty()) return false
        if (scope != null) {
            if (hold.profileId != scope.profileId) return false
            if (hold.ceiling != scope.ceiling) return false
            val heldLanguage = hold.languageTag?.trim()?.lowercase()?.ifBlank { "en" } ?: "en"
            if (heldLanguage != scope.normalizedLanguage) return false
        }
        if (pin.source != LibrarySource.BINGECAT_LIST.name) return true
        return hold.mappedId == mappedId
    }

    /**
     * Stores [cards] as [pin]'s last good rows.
     *
     * Only a non-empty list is written: that is the rule the hold exists for,
     * and enforcing it here means no caller can forget it.
     */
    fun put(
        context: Context,
        pin: LibraryHomeRailPin,
        cards: List<PinnedRailHoldCard>,
        mappedId: Long?,
        nowMs: Long = System.currentTimeMillis(),
        scope: PinnedHoldScope? = null
    ) {
        if (cards.isEmpty()) return
        synchronized(cacheLock) {
            val name = prefsName(context)
            val raw = prefs(context).getString(KEY_BLOB, null) ?: ""
            val current = parseLocked(name, raw).filterNot { it.key == pin.key }
            val identityMappedId = if (pin.source == LibrarySource.BINGECAT_LIST.name) mappedId else null
            val next = (
                current +
                    PinnedRailHold(
                        source = pin.source,
                        id = pin.id,
                        name = pin.name,
                        mappedId = identityMappedId,
                        savedAtMs = nowMs,
                        cards = cards.take(MAX_CARDS),
                        profileId = scope?.profileId,
                        ceiling = scope?.ceiling,
                        languageTag = scope?.normalizedLanguage
                    )
                )
                .takeLast(MAX_HOLDS)
            writeLocked(context, name, next)
        }
    }

    /**
     * Drops the holds of pins that are no longer pinned.
     *
     * A hold is a promise about a PIN; an explicit unpin is the viewer saying
     * the rail is not wanted, so its rows stop being held at the same moment.
     */
    fun retain(context: Context, pins: List<LibraryHomeRailPin>) {
        val keep = pins.mapTo(mutableSetOf()) { it.key }
        synchronized(cacheLock) {
            val name = prefsName(context)
            val raw = prefs(context).getString(KEY_BLOB, null) ?: ""
            val current = parseLocked(name, raw)
            val next = current.filter { it.key in keep }
            if (next.size == current.size) return
            writeLocked(context, name, next)
        }
    }

    /**
     * Notes one settled authoritative-empty answer for [pin].
     *
     * Returns true when this answer cleared the hold (the second consecutive
     * empty). A single transient empty keeps the hold with its streak bumped; a
     * fresh non-empty read replaces the hold and resets the streak through
     * [put]. A hold that is gone stays gone.
     */
    fun noteEmptyAnswer(
        context: Context,
        pin: LibraryHomeRailPin,
        mappedId: Long?,
        scope: PinnedHoldScope? = null
    ): Boolean {
        synchronized(cacheLock) {
            val name = prefsName(context)
            val raw = prefs(context).getString(KEY_BLOB, null) ?: ""
            val current = parseLocked(name, raw)
            val index = current.indexOfFirst { matches(pin, it, mappedId, scope) }
            if (index < 0) return false
            val hold = current[index]
            val verdict = emptyAnswerVerdict(hold.emptyAnswers)
            if (verdict == EmptyAnswerVerdict.DROP_HOLD) {
                writeLocked(context, name, current.filterIndexed { i, _ -> i != index })
                return true
            }
            val updated = current.toMutableList()
            updated[index] = hold.copy(emptyAnswers = hold.emptyAnswers + 1)
            writeLocked(context, name, updated)
            return false
        }
    }

    /** Drops specific pins' holds (a prune just removed them). */
    fun drop(context: Context, keys: Collection<String>) {
        if (keys.isEmpty()) return
        val dropped = keys.toSet()
        synchronized(cacheLock) {
            val name = prefsName(context)
            val raw = prefs(context).getString(KEY_BLOB, null) ?: ""
            val current = parseLocked(name, raw)
            val next = current.filterNot { it.key in dropped }
            if (next.size == current.size) return
            writeLocked(context, name, next)
        }
    }

    private fun writeLocked(context: Context, name: String, holds: List<PinnedRailHold>) {
        val encoded = runCatching { adapter.toJson(PinnedRailHoldsBlob(holds)) }.getOrNull()
            ?: return
        prefs(context).edit().putString(KEY_BLOB, encoded).apply()
        parsedCache[name] = encoded to holds
    }

    private fun prefs(context: Context) =
        Prefs.file(context, ProfileStorage.prefsName(context, PREFS))
}
