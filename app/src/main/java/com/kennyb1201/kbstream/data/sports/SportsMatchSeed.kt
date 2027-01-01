package com.kennyb1201.kbstream.data.sports

import android.content.Context
import com.kennyb1201.kbstream.data.iptv.GuideMatchKey
import com.kennyb1201.kbstream.data.iptv.IptvChannel
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import java.security.MessageDigest
import java.util.Calendar
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The last fully filed match map, used ONLY as a paint seed (spec 2026-12-22,
 * Batch F).
 *
 * A cold reopen paints the channel lines the previous pass settled immediately,
 * while the ordinary matching pass still runs and replaces the seed wholesale.
 * The seed is never an answer: `_matchingDone` stays false until reconciliation,
 * "Not in your playlist" never paints from cache, and a failed/subset pass never
 * writes here.
 *
 * Per profile (ProfileStorage file), ids only, no titles/teams/URLs. Bounded to
 * [MAX_CARDS] cards; an oversize slate is deliberately not stored.
 */
internal object SportsMatchSeed {

    private const val PREFS_BASE = "sports_match_seed"
    private const val KEY_STORE = "sports_match_seed"

    /** A card cap beyond any ordinary day's slate; oversize slates are not stored. */
    const val MAX_CARDS = 400

    /** Same day only, and no older than six hours. */
    const val TTL_MS = 6L * 60L * 60L * 1000L

    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    internal data class Store(
        val key: String = "",
        val savedAtMs: Long = 0L,
        val dayOffset: Int = 0,
        val matches: Map<String, List<String>> = emptyMap(),
        /** Batch E1: per-card broadcast digest, so one flexed card filters alone. */
        val broadcasts: Map<String, String> = emptyMap(),
    )

    internal enum class SaveOutcome { SAVED, EMPTY, OVERSIZE }

    internal fun key(
        matchKey: String,
        playlistUrls: List<String>,
        orderedChannelIds: List<String>,
        guideSources: List<String>,
        guideStamps: Map<String, String>,
        profileId: String,
        kidsIdentity: String,
        visibleChannelIds: List<String>,
        dayOffset: Int,
    ): String = buildString {
        append(digest(matchKey)).append('|')
        append(digest(playlistUrls.sorted().joinToString("\n"))).append('|')
        append(GuideMatchKey.playlistFingerprint(orderedChannelIds)).append('|')
        append(
            digest(
                guideSources.sorted().joinToString("\n") { url ->
                    "$url#${guideStamps[url].orEmpty()}"
                }
            )
        ).append('|')
        append(profileId).append('|')
        append(kidsIdentity).append('|')
        append(GuideMatchKey.playlistFingerprint(visibleChannelIds)).append('|')
        append(dayOffset)
    }

    /** Encodes ids only; null when the slate is over [MAX_CARDS]. */
    internal fun encode(
        key: String,
        dayOffset: Int,
        matches: Map<String, List<IptvChannel>>,
        nowMs: Long,
        broadcasts: Map<String, List<String>> = emptyMap(),
    ): String? {
        if (matches.size > MAX_CARDS) return null
        val ids = LinkedHashMap<String, List<String>>(matches.size)
        matches.forEach { (cardId, channels) ->
            ids[cardId] = channels.take(SportsChannelMatcher.MAX_MATCHES).map { it.id }
        }
        val broadcastDigests = broadcasts
            .filterKeys { it in ids }
            .mapValues { (_, names) -> broadcastDigest(names) }
        return json.encodeToString(
            Store.serializer(),
            Store(
                key = key,
                savedAtMs = nowMs,
                dayOffset = dayOffset,
                matches = ids,
                broadcasts = broadcastDigests,
            )
        )
    }

    internal fun broadcastDigest(names: List<String>): String =
        digest(names.joinToString("\u001f"))

    internal fun decode(raw: String): Store? =
        runCatching { json.decodeFromString(Store.serializer(), raw) }.getOrNull()

    /** Same calendar day and within [TTL_MS]; a key/day mismatch is a miss. */
    internal fun isFresh(
        store: Store,
        expectedKey: String,
        dayOffset: Int,
        nowMs: Long,
    ): Boolean {
        if (store.key != expectedKey) return false
        return isFreshIdentity(store, dayOffset, nowMs)
    }

    internal fun isFreshIdentity(store: Store, dayOffset: Int, nowMs: Long): Boolean {
        if (store.dayOffset != dayOffset) return false
        if (store.savedAtMs <= 0L) return false
        val age = nowMs - store.savedAtMs
        if (age < 0L || age > TTL_MS) return false
        return sameLocalDay(store.savedAtMs, nowMs)
    }

    /**
     * Whether [storedKey] and [expectedKey] name the same lineup, guide,
     * profile, kids set and day. The first segment is the slate digest, which
     * can differ while an incremental refresh has only some sections landed.
     */
    internal fun sameIdentityExceptSlate(storedKey: String, expectedKey: String): Boolean =
        storedKey.substringAfter('|', "") == expectedKey.substringAfter('|', "")

    internal fun resolve(
        store: Store,
        channelById: Map<String, IptvChannel>,
    ): Map<String, List<IptvChannel>> {
        val out = LinkedHashMap<String, List<IptvChannel>>()
        store.matches.forEach { (cardId, ids) ->
            // Unknown ids are dropped from the seed, preserving the stored
            // order of the rest. A partial seed still paints; revalidation
            // decides the final answer.
            val channels = ids.mapNotNull { id -> channelById[id] }
            if (channels.isNotEmpty()) out[cardId] = channels
        }
        return out
    }

    /** Loads and validates the seed; corrupt JSON is cleared and reads as a miss. */
    suspend fun load(
        context: Context,
        expectedKey: String,
        dayOffset: Int,
        channelById: Map<String, IptvChannel>,
        nowMs: Long = System.currentTimeMillis(),
    ): Map<String, List<IptvChannel>>? {
        val prefs = prefs(context)
        val raw = prefs.getString(KEY_STORE, null) ?: return null
        val store = decode(raw)
        if (store == null) {
            runCatching { prefs.edit().remove(KEY_STORE).apply() }
            return null
        }
        if (!isFresh(store, expectedKey, dayOffset, nowMs)) return null
        return resolve(store, channelById)
    }

    /**
     * Partial-slate paint for an incremental refresh (Batch E1): the identity
     * segments other than the slate must match, and each card must still name
     * the same broadcast list. One flexed or reordered card drops only itself.
     */
    suspend fun loadForSlate(
        context: Context,
        expectedKey: String,
        currentCardIds: Set<String>,
        dayOffset: Int,
        channelById: Map<String, IptvChannel>,
        currentBroadcasts: Map<String, List<String>> = emptyMap(),
        nowMs: Long = System.currentTimeMillis(),
    ): Map<String, List<IptvChannel>>? {
        val prefs = prefs(context)
        val raw = prefs.getString(KEY_STORE, null) ?: return null
        val store = decode(raw)
        if (store == null) {
            runCatching { prefs.edit().remove(KEY_STORE).apply() }
            return null
        }
        if (!isFreshIdentity(store, dayOffset, nowMs)) return null
        val fullKeyMatches = store.key == expectedKey
        if (!fullKeyMatches && !sameIdentityExceptSlate(store.key, expectedKey)) return null
        return resolve(store, channelById).filter { (cardId, _) ->
            if (cardId !in currentCardIds) return@filter false
            val stored = store.broadcasts[cardId]
            val current = currentBroadcasts[cardId]
            if (stored != null && current != null) {
                return@filter stored == broadcastDigest(current)
            }
            // A legacy store without a card digest only seeds on a full match.
            fullKeyMatches
        }
    }

    /** Writes only a completely filed pass. */
    fun save(
        context: Context,
        key: String,
        dayOffset: Int,
        matches: Map<String, List<IptvChannel>>,
        broadcasts: Map<String, List<String>> = emptyMap(),
        nowMs: Long = System.currentTimeMillis(),
    ): SaveOutcome {
        if (matches.isEmpty()) return SaveOutcome.EMPTY
        if (matches.size > MAX_CARDS) return SaveOutcome.OVERSIZE
        val raw = encode(key, dayOffset, matches, nowMs, broadcasts) ?: return SaveOutcome.OVERSIZE
        runCatching { prefs(context).edit().putString(KEY_STORE, raw).apply() }
        return SaveOutcome.SAVED
    }

    fun clear(context: Context) {
        runCatching { prefs(context).edit().remove(KEY_STORE).apply() }
    }

    private fun sameLocalDay(firstMs: Long, secondMs: Long): Boolean {
        val a = Calendar.getInstance().apply { timeInMillis = firstMs }
        val b = Calendar.getInstance().apply { timeInMillis = secondMs }
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
            a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    }

    private fun digest(raw: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun prefs(context: Context) =
        Prefs.file(
            context.applicationContext,
            ProfileStorage.prefsName(context.applicationContext, PREFS_BASE)
        )
}
