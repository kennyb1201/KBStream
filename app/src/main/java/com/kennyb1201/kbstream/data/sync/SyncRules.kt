package com.kennyb1201.kbstream.data.sync

import com.kennyb1201.kbstream.data.cache.WatchedStatusEntity
import com.kennyb1201.kbstream.data.history.WatchHistoryEntity
import com.kennyb1201.kbstream.data.images.ImageOverrideEntity
import com.kennyb1201.kbstream.data.images.ImageOverrides
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Pure rules behind the sync layer, extracted so they can be unit tested
 * without Android, Room, or a live Supabase client.
 *
 * Everything here is deliberately side-effect free: the correctness of
 * profile isolation and of the poisoned-row cleanup is decided by these
 * functions, and the (unavailable in a plain JVM test) I/O is done by the
 * callers.
 */

/**
 * Profile-scoped row keys: "<stored>" is either the legacy bare key
 * ("movie::tt123") or the scoped form "p:<profileId>:movie::tt123".
 */
internal object SyncKeys {

    const val SCOPE_PREFIX = "p:"

    fun scoped(originalKey: String, profileId: String?): String {
        profileId ?: return originalKey
        return "$SCOPE_PREFIX$profileId:$originalKey"
    }

    fun unscoped(storedKey: String): String =
        if (storedKey.startsWith(SCOPE_PREFIX)) {
            storedKey.substringAfter(SCOPE_PREFIX).substringAfter(':')
        } else {
            storedKey
        }

    /** The profile id a stored key is scoped to, or null for legacy rows. */
    fun scopeOf(storedKey: String): String? {
        if (!storedKey.startsWith(SCOPE_PREFIX)) return null
        return storedKey.substringAfter(SCOPE_PREFIX).substringBefore(':').ifEmpty { null }
    }

    /**
     * True when [storedKey] belongs to [profileId]. A null [profileId] means
     * "no profile system yet" (legacy startup), which only matches legacy
     * unscoped rows.
     */
    fun matchesProfile(storedKey: String, profileId: String?): Boolean {
        profileId ?: return !storedKey.startsWith(SCOPE_PREFIX)
        return storedKey.startsWith("$SCOPE_PREFIX$profileId:")
    }
}

/**
 * Server-side scope for one sync pull (Batch F, fifth sweep).
 *
 * The sync tables carry no profile column: a row's profile is encoded in its
 * key column ("p:<profileId>:<originalKey>" for scoped rows, a bare key for
 * legacy unscoped rows, and "profiles" for the account-wide profiles blob).
 * The server filter is built from exactly the same prefixes/exact keys that
 * [matches] checks, so the query returns the rows the old client-side filter
 * kept instead of downloading every profile's rows and discarding them.
 */
internal data class SyncPullScope(
    val prefixes: List<String> = emptyList(),
    val exactKeys: Set<String> = emptySet(),
    val legacyUnscoped: Boolean = false,
) {
    val isEmpty: Boolean
        get() = prefixes.isEmpty() && exactKeys.isEmpty() && !legacyUnscoped

    fun matches(storedKey: String): Boolean {
        if (legacyUnscoped && !storedKey.startsWith(SyncKeys.SCOPE_PREFIX)) return true
        if (prefixes.any { prefix -> storedKey.startsWith(prefix) }) return true
        return storedKey in exactKeys
    }

    companion object {
        const val SCOPE_LIKE_PATTERN = "p:%"
    }
}

internal object SyncPullScopes {

    /** History / watched / overrides: one profile's key prefix (or legacy rows). */
    fun forProfile(profileId: String?): SyncPullScope =
        if (profileId == null) {
            SyncPullScope(legacyUnscoped = true)
        } else {
            SyncPullScope(prefixes = listOf("${SyncKeys.SCOPE_PREFIX}$profileId:"))
        }

    /**
     * Prefs: the account-wide profiles blob, the active profile's rows (or
     * legacy rows when no profile exists), and every known local profile's
     * SECRET rows (which are applied by owner on cold start). Mirrors the
     * client filter in pullPrefs exactly.
     */
    fun forPrefs(
        profileId: String?,
        knownProfileIds: Collection<String>,
        deletedProfileIds: Collection<String>,
        secretKeys: Set<String>,
    ): SyncPullScope {
        val known = knownProfileIds
            .filter { it.isNotBlank() && it !in deletedProfileIds }
            .distinct()
        val exact = LinkedHashSet<String>()
        exact += PrefsPayloadBuilder.KEY_PROFILES
        known.forEach { owner ->
            secretKeys.forEach { key ->
                if (key != PrefsPayloadBuilder.KEY_PROFILES) {
                    exact += SyncKeys.scoped(key, owner)
                }
            }
        }
        val prefixes = if (profileId == null) {
            emptyList()
        } else {
            listOf("${SyncKeys.SCOPE_PREFIX}$profileId:")
        }
        return SyncPullScope(
            prefixes = prefixes,
            exactKeys = exact,
            legacyUnscoped = profileId == null,
        )
    }

    /**
     * The old client-side prefs filter, plus its allowed-secret-owner rule.
     * Pinned against [forPrefs] by the fixture test so the server query and the
     * client check can never disagree about which rows belong to this device.
     */
    fun prefsClientKeeps(
        storedKey: String,
        profileId: String?,
        knownProfileIds: Collection<String>,
        deletedProfileIds: Collection<String>,
        secretKeys: Set<String>,
    ): Boolean {
        if (storedKey == PrefsPayloadBuilder.KEY_PROFILES) return true
        val owner = SyncKeys.scopeOf(storedKey)
        if (owner != null && SyncKeys.unscoped(storedKey) in secretKeys) {
            return owner in knownProfileIds && owner !in deletedProfileIds
        }
        return SyncKeys.matchesProfile(storedKey, profileId)
    }
}

/**
 * Realtime socket gate (Batch F, fifth sweep).
 *
 * A truly signed-out cold start (no live session and no saved refresh token)
 * opens no websocket and sends no heartbeat. A signed-in cold start still
 * connects before session restore can raise the first auth event. Interactive
 * sign-in from signed-out attaches the socket through subscribe, and
 * supabase-kt 3.9.0 ignores auth fan-out on an unconnected client, so the old
 * "Websocket not yet initialized" crash cannot re-enter.
 */
internal object SyncRealtimeGate {

    fun connectOnStart(signedIn: Boolean, hasSavedRefreshToken: Boolean): Boolean =
        signedIn || hasSavedRefreshToken

    fun pauseForBackground(signedIn: Boolean, foreground: Boolean): Boolean =
        signedIn && !foreground
}

/**
 * Which profile a namespaced store resolves to.
 *
 * [storedActiveId] is the id the profiles store has persisted and [ids] is the
 * profile list in its stored order — the same pair (stored id, else first
 * profile) [ProfileManager.init] activates. Both halves must agree: there is a
 * real window where nothing is bound in memory yet (Application.onCreate
 * constructs profile-scoped singletons before MainActivity runs init), and in
 * that window a store that cannot name a profile falls back to the legacy
 * un-namespaced name — which is how one profile's data got read from, and
 * written into, the shared store instead of its own.
 */
internal object ProfileScopeRules {

    fun resolve(storedActiveId: String?, ids: List<String>): String? =
        ids.firstOrNull { it == storedActiveId } ?: ids.firstOrNull()
}

/**
 * Merge decision for every pulled row: the remote copy wins only when it is
 * strictly NEWER. Equal timestamps keep the local row, which is what stops a
 * pull from re-writing (and re-invalidating caches for) every row on every
 * sync.
 */
internal fun remoteWins(remoteUpdated: Long, localUpdated: Long): Boolean =
    remoteUpdated > localUpdated

/**
 * The history merge decision: the same newest-write-wins rule as [remoteWins],
 * plus a deterministic tie-break for an exact-millisecond collision.
 *
 * Equal stamps are vanishingly rare (two devices have to write the same row in
 * the same millisecond), but the old rule simply kept the local copy on a tie,
 * so the two devices each kept their own forever and never converged. When
 * both sides can hand in a [remoteToken]/[localToken] the larger one wins on
 * BOTH devices, so a tie resolves to one shared row instead of two diverging
 * ones. [HistoryTombstoneRules.mergeToken] supplies those tokens, and makes a
 * delete outrank a live row at the same stamp.
 *
 * A missing token (a row written by a build that predates this) falls back to
 * the old behaviour: keep the local row.
 */
internal fun historyRemoteWins(
    remoteUpdated: Long,
    remoteToken: String,
    localUpdated: Long,
    localToken: String?,
    nowMs: Long = System.currentTimeMillis()
): Boolean {
    val remoteIsTombstone = remoteToken.startsWith("~tombstone:")
    val localIsTombstone = localToken?.startsWith("~tombstone:") == true
    val remoteFuture = remoteUpdated > nowMs + HistoryTombstoneRules.MAX_FUTURE_SKEW_MS
    val localFuture = localUpdated > nowMs + HistoryTombstoneRules.MAX_FUTURE_SKEW_MS
    // Batch I4: a fast-clock live stamp cannot resurrect a delete on either side.
    if (remoteFuture && !remoteIsTombstone && localIsTombstone) return false
    if (localFuture && !localIsTombstone && remoteIsTombstone) return true
    val remoteClamped = HistoryTombstoneRules.clampStamp(remoteUpdated, nowMs)
    val localClamped = HistoryTombstoneRules.clampStamp(localUpdated, nowMs)
    if (remoteClamped != localClamped) return remoteClamped > localClamped
    if (localToken == null) return false
    return remoteToken > localToken
}

/**
 * Scope rule for the bulk push passes (history, watched markers, prefs).
 *
 * Every pass captures the ACTIVE profile id first and then reads rows or
 * builds blobs — both of which resolve the active profile AGAIN. A profile
 * switch in between made the DATA one profile's and the SCOPE another's. Two
 * reports came out of that: phantom watched markers on the profile you
 * switched to, and "my Simkl session / MDBList key followed me onto another
 * profile" — the tracker credentials of the profile you left, filed under the
 * profile you switched to, which then pushed its plays into the wrong
 * account.
 *
 * A pass may therefore only publish while the profile it captured is still
 * the active one. A switched-away pass is simply dropped: the incoming
 * profile's own push is triggered by the switch, and rows already enqueued
 * live carry their scope from enqueue time.
 */
internal object PushScopeRules {

    fun scopeStillActive(capturedProfileId: String?, activeProfileId: String?): Boolean =
        capturedProfileId == activeProfileId
}

/**
 * Publish/apply rules for the Trakt session blob.
 *
 * The shape is Simkl's ([SimklAuthRules]) because the failure modes are the
 * same ones: the blob is account-wide FULL REPLACE, and a device that never
 * connected Trakt must not publish its blanks over a live session. Two rules
 * are therefore identical - publish only with a token or a deliberate
 * disconnect, and only a tombstoned blank may clear a live session.
 *
 * Trakt adds a third: its tokens EXPIRE and its refresh tokens are
 * single-use, so a session blob can be stale. Applying one blindly would let
 * a device holding an expired session overwrite a sibling's freshly refreshed
 * one on the next bulk push, and the viewer would be signed out everywhere
 * until they refreshed again. [shouldAdopt] therefore refuses a remote session
 * that has already expired when the local one is still live - except when the
 * account slug differs, because a deliberate reconnect to another account
 * must always win, however soon that account's token expires.
 */
internal object TraktAuthRules {

    /** Payload field marking a blank session as a deliberate sign-out. */
    const val SIGNED_OUT_FIELD = "signed_out"

    /** Payload field carrying the account the session belongs to. */
    const val ACCOUNT_SLUG_FIELD = "account_slug"

    /**
     * Whether this device may publish its session row.
     *
     * A deliberate disconnect (blank token plus tombstone) always publishes.
     * A refused pair never publishes: putting it over the account row signs
     * every sibling out. An expired pair never publishes either unless its
     * expiry is unreadable (0, an older build's row).
     */
    fun shouldPublish(
        accessToken: String?,
        signedOut: Boolean,
        needsReconnect: Boolean = false,
        expiresAtEpochMillis: Long = 0L,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean = when {
        accessToken.isNullOrBlank() -> signedOut
        needsReconnect -> false
        else -> expiresAtEpochMillis <= 0L || expiresAtEpochMillis > nowMs
    }

    fun clearsSession(accessToken: String?, signedOut: Boolean): Boolean =
        accessToken.isNullOrBlank() && signedOut

    /**
     * Whether a pulled session may replace the local one.
     *
     * Generation is the ordering (spec 2026-12-29, A1): an incoming pair
     * older than the local one is refused whatever its expiry says. At the
     * same generation a different pair keeps the local session - a loser's
     * stale copy must not undo the winner - except when both sides name a
     * different account, because a deliberate reconnect must win. A newer
     * generation is the sibling's rotated pair and is adopted.
     */
    fun shouldAdopt(
        incomingAccess: String?,
        incomingExpiresAt: Long,
        incomingAccountSlug: String?,
        localAccess: String?,
        localExpiresAt: Long,
        localAccountSlug: String?,
        nowMs: Long,
        incomingGeneration: Long = 0L,
        localGeneration: Long = 0L
    ): Boolean {
        if (incomingAccess.isNullOrBlank()) return false
        if (localAccess == null) return true
        if (incomingGeneration < localGeneration) return false
        // A reconnect to another account wins even when its generation is not
        // ahead - but only when BOTH sides name an account. A slug this device
        // has not recorded yet is not evidence of a different account.
        if (
            !incomingAccountSlug.isNullOrBlank() &&
            !localAccountSlug.isNullOrBlank() &&
            incomingAccountSlug != localAccountSlug
        ) {
            return true
        }
        if (localAccess == incomingAccess) return true
        if (incomingGeneration > localGeneration) return true
        // Equal generation + different pair: keep the local pair. Expiry is
        // not an ordering and must not mask a same-generation stale echo.
        return false
    }
}

/**
 * Publish/apply rules for the BingeCat session blob.
 *
 * The shape is Trakt's ([TraktAuthRules]) because BingeCat's grant has the same
 * two hazards. Its access tokens expire and its refresh tokens can rotate, so
 * only part of the session would leave a sibling working for a while and then
 * stranded; and the blob is account-wide FULL REPLACE, so a device that has
 * simply never connected BingeCat must publish nothing rather than blank out
 * the account's session. The two rules are therefore the same - publish only
 * with a token or a deliberate disconnect, and only a tombstoned blank may
 * clear a live session.
 *
 * One rule is deliberately NOT Trakt's: there is no account identity to
 * compare. BingeCat's `scope` describes what the grant was allowed, not which
 * account it belongs to, so a "different account must always win" test cannot
 * be written - an expired remote session is never adopted (spec 2026-11-27, F2),
 * and a reconnect to another account is adopted on its first pull because it is
 * live and minted a newer generation.
 *
 * And one rule BingeCat has that the other legs do not need: its pair ROTATES on
 * every refresh, so the row's ordering has to be explicit. [BingeCatToken.generation]
 * is what makes "newer" a fact rather than an inference from expiry - see
 * [shouldAdopt] and [shouldPublish], the two ends of the cascade that took three
 * devices down together.
 */
internal object BingeCatAuthRules {

    /** Payload field marking a blank session as a deliberate sign-out. */
    const val SIGNED_OUT_FIELD = "signed_out"

    /**
     * Whether this device may publish its session row at all (F1, 2026-11-27).
     *
     * The row is account-wide and last-write-wins, so publishing is not a
     * statement about this device's state - it OVERWRITES every sibling's
     * session. Three shapes therefore never publish:
     *
     *  - **A pair the server refused.** [needsReconnect] is set exactly when a
     *    401/`invalid_grant` said this pair is dead (or the refresh token it
     *    came with has been consumed by a winning rotation), and the store keeps
     *    it deliberately. Publishing it wrote the dead pair over the winner's
     *    live one with a FRESH `updatedAt`, and that is the cascade that took all
     *    three devices down at once: the loser was passive for calls but still
     *    the loudest publisher in the account.
     *  - **An expired pair this device has not refreshed.** It carries nothing a
     *    sibling cannot derive from its own pair, and writing it over a live row
     *    is how a merely-expired session becomes everyone's dead one. The first
     *    device to USE BingeCat refreshes and publishes a live pair, so nothing
     *    is lost by staying quiet here.
     *  - **A blank store with no tombstone** (a profile that never connected),
     *    which is the original rule.
     *
     * A deliberate disconnect still publishes: its token is blank and its
     * tombstone is the whole message, and this is the one shape that must reach
     * every device.
     *
     * An expiry this device cannot read (0 = absent, an older build's row) is
     * published: refusing that would drop a login the row exists to share.
     */
    fun shouldPublish(
        accessToken: String?,
        signedOut: Boolean,
        needsReconnect: Boolean,
        expiresAtEpochMillis: Long,
        nowMs: Long
    ): Boolean = when {
        // The tombstone: a blank token plus the marker. A token AND the marker
        // is not a disconnect (save() retires the marker), so it falls through.
        signedOut && accessToken.isNullOrBlank() -> true
        accessToken.isNullOrBlank() -> false
        needsReconnect -> false
        else -> expiresAtEpochMillis <= 0L || expiresAtEpochMillis > nowMs
    }

    fun clearsSession(accessToken: String?, signedOut: Boolean): Boolean =
        accessToken.isNullOrBlank() && signedOut

    /**
     * Whether a pulled session may replace the local one.
     *
     * Same access token: yes - a refresh on the other device rotated the pair
     * and pushed the new expiry, and this device needs it.
     *
     * Otherwise a pair is adopted only when it is genuinely NEWER than this
     * device's, and there are two tests for that, in order:
     *
     *  - **Generation** ([BingeCatToken.generation]), which is the explicit one:
     *    a strictly newer pair is the sibling's rotation; a strictly older one is
     *    an echo of a pair this device has already replaced (or a loser's
     *    consumed one) and is refused whatever its timestamps say.
     *  - **Liveness**, for rows written before the counter existed (both sides
     *    generation 0) and for a tie. Same generation and the incoming pair
     *    LIVE is a reconnect or a first row, so it wins; an EXPIRED incoming pair
     *    is refused outright.
     *
     * That last clause used to read `incomingLive || !localLive`, which adopted
     * an expired incoming pair whenever the local one had also expired - the
     * exact window the cascade used. "Local expired too" is not a reason to take
     * someone else's dead pair: the local refresh token is either still valid
     * (refresh it) or dead (the incoming one is no better, and adopting it only
     * destroys the local copy).
     */
    fun shouldAdopt(
        incomingAccess: String?,
        incomingExpiresAt: Long,
        incomingGeneration: Long,
        localAccess: String?,
        localGeneration: Long,
        nowMs: Long
    ): Boolean {
        if (incomingAccess.isNullOrBlank()) return false
        if (localAccess == null) {
            // No local session is nothing to protect, but it is also no reason
            // to install a DEAD one: an already-expired pair cannot read, and
            // its refresh token is usually the one BingeCat consumed when it
            // issued the copy the sibling has since refreshed. Adopting it is
            // how a device ends up reporting "connected" while every call
            // fails with `no-token` (field report, build 253). An expiry this
            // device cannot read (0 = absent) is still adopted: refusing that
            // would drop the login the row exists to share.
            return incomingExpiresAt <= 0L || incomingExpiresAt > nowMs
        }
        if (localAccess == incomingAccess) return true
        if (incomingGeneration > localGeneration) return true
        if (incomingGeneration < localGeneration) return false
        return incomingExpiresAt > nowMs
    }

    /**
     * The refresh token to keep when [shouldAdopt] accepts a pulled session.
     *
     * BingeCat ROTATES the pair on refresh, so a blob can carry the same access
     * token and an OLDER expiry - a stale echo of a session this device has
     * already renewed. Taking that blob's refresh token would replace a working
     * one with the token BingeCat consumed when it minted the newer pair, and
     * the next expiry would be permanent: every refresh refused, the mapping
     * untouched, and nothing but `no-token` in the trace.
     *
     * So a session whose access token matches this device's but whose expiry is
     * older keeps the LOCAL refresh token; a blank incoming refresh token never
     * erases one either (a sibling on an older build publishes it blank).
     */
    fun adoptedRefreshToken(
        incomingAccess: String?,
        incomingRefresh: String?,
        incomingExpiresAt: Long,
        localAccess: String?,
        localRefresh: String?,
        localExpiresAt: Long,
        incomingGeneration: Long = 0L,
        localGeneration: Long = 0L
    ): String? = when {
        incomingRefresh.isNullOrBlank() -> localRefresh
        localAccess == null -> incomingRefresh
        // Generation first (F3): a strictly newer pair's refresh token is the
        // one that works, even when the incoming access token is the one this
        // device is already holding (it was just refreshed over the same row).
        incomingGeneration > localGeneration -> incomingRefresh
        incomingGeneration < localGeneration -> localRefresh
        localAccess == incomingAccess && incomingExpiresAt < localExpiresAt -> localRefresh
        else -> incomingRefresh
    }
}

/**
 * The refresh token to keep when a leg with a ROTATING pair adopts a pulled
 * session (Kitsu and MAL; [BingeCatAuthRules.adoptedRefreshToken] is the same
 * decision for BingeCat).
 *
 * A blob can carry the same access token and an OLDER expiry - a stale echo of
 * a session this device has already renewed - and taking that blob's refresh
 * token would replace a working one with the token the provider consumed when
 * it minted the newer pair. A blank incoming refresh token never erases a local
 * one either: a sibling on an older build publishes it blank.
 */
internal fun adoptedRotatingRefreshToken(
    incomingAccess: String?,
    incomingRefresh: String?,
    incomingExpiresAt: Long,
    localAccess: String?,
    localRefresh: String?,
    localExpiresAt: Long
): String? = when {
    incomingRefresh.isNullOrBlank() -> localRefresh
    localAccess == null -> incomingRefresh
    localAccess == incomingAccess && incomingExpiresAt < localExpiresAt -> localRefresh
    else -> incomingRefresh
}

/**
 * Publish/apply rules for the Kitsu session blob.
 *
 * The shape is Trakt's ([TraktAuthRules]): the blob is a per-profile FULL
 * REPLACE, so a profile that never connected Kitsu publishes nothing and only a
 * deliberate disconnect publishes a tombstone. The session travels whole -
 * access token (30 days), refresh token (rotates on use), expiry and viewer id -
 * because a refresh on the sibling device consumes the refresh token this
 * device holds, and an access-token-only blob would strand it at its next
 * expiry (spec 2026-11-13, tracker auth sessions device-to-device).
 *
 * One rule differs from Trakt's because the grant differs: with NO local
 * session an already-expired incoming session is still adopted. That looks like
 * the BingeCat trap, and is not - the refresh token is the valuable half and it
 * mints a fresh access token on first use, whereas refusing it would drop the
 * login this row exists to share.
 */
internal object KitsuAuthRules {

    /** Payload field marking a blank session as a deliberate sign-out. */
    const val SIGNED_OUT_FIELD = "signed_out"

    fun shouldPublish(
        accessToken: String?,
        signedOut: Boolean,
        needsReconnect: Boolean = false,
        expiresAtEpochMillis: Long = 0L,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean = when {
        accessToken.isNullOrBlank() -> signedOut
        needsReconnect -> false
        else -> expiresAtEpochMillis <= 0L || expiresAtEpochMillis > nowMs
    }

    fun clearsSession(accessToken: String?, signedOut: Boolean): Boolean =
        accessToken.isNullOrBlank() && signedOut

    /**
     * Whether a pulled session may replace the local one.
     *
     * Same access token: yes - a refresh on the other device rotated the pair
     * and pushed the new expiry. No local session: yes, even when the incoming
     * access token has already expired (the refresh token is what arrives), a
     * case [MalAuthRules] shares. Different Kitsu account (both sides name a
     * `viewer_id`): yes - a deliberate reconnect always wins. Otherwise adopt
     * unless the incoming session has expired and the local one has not.
     */
    fun shouldAdopt(
        incomingAccess: String?,
        incomingExpiresAt: Long,
        incomingAccountId: String?,
        localAccess: String?,
        localExpiresAt: Long,
        localAccountId: String?,
        nowMs: Long,
        incomingGeneration: Long = 0L,
        localGeneration: Long = 0L
    ): Boolean {
        if (incomingAccess.isNullOrBlank()) return false
        if (localAccess == null) return true
        if (incomingGeneration < localGeneration) return false
        if (
            !incomingAccountId.isNullOrBlank() &&
            !localAccountId.isNullOrBlank() &&
            incomingAccountId != localAccountId
        ) {
            return true
        }
        if (localAccess == incomingAccess) return true
        return incomingGeneration > localGeneration
    }

    /** See [adoptedRotatingRefreshToken]. */
    fun adoptedRefreshToken(
        incomingAccess: String?,
        incomingRefresh: String?,
        incomingExpiresAt: Long,
        localAccess: String?,
        localRefresh: String?,
        localExpiresAt: Long
    ): String? = adoptedRotatingRefreshToken(
        incomingAccess = incomingAccess,
        incomingRefresh = incomingRefresh,
        incomingExpiresAt = incomingExpiresAt,
        localAccess = localAccess,
        localRefresh = localRefresh,
        localExpiresAt = localExpiresAt
    )
}

/**
 * Publish/apply rules for the MyAnimeList session blob.
 *
 * Kitsu's rules ([KitsuAuthRules]) exactly, with one deliberate omission: MAL
 * keeps NO account identity in its store (nothing names the MAL user), so there
 * is no different-account fast path. Inventing one - a user id derived from
 * somewhere else, a name cached beside the token - would be a new credential
 * field in the blob for a case the liveness rule already covers: a reconnect to
 * another account is adopted because it is live.
 *
 * MAL's access token lives one hour and its refresh token one month, which makes
 * this the leg where a refresh actually has to reach the sibling the same day
 * (spec 2026-11-13, F7/S4).
 */
internal object MalAuthRules {

    /** Payload field marking a blank session as a deliberate sign-out. */
    const val SIGNED_OUT_FIELD = "signed_out"

    fun shouldPublish(
        accessToken: String?,
        signedOut: Boolean,
        needsReconnect: Boolean = false,
        expiresAtEpochMillis: Long = 0L,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean = when {
        accessToken.isNullOrBlank() -> signedOut
        needsReconnect -> false
        else -> expiresAtEpochMillis <= 0L || expiresAtEpochMillis > nowMs
    }

    fun clearsSession(accessToken: String?, signedOut: Boolean): Boolean =
        accessToken.isNullOrBlank() && signedOut

    /**
     * Whether a pulled session may replace the local one (see
     * [KitsuAuthRules.shouldAdopt]; the account half is absent here on purpose).
     */
    fun shouldAdopt(
        incomingAccess: String?,
        incomingExpiresAt: Long,
        localAccess: String?,
        localExpiresAt: Long,
        nowMs: Long,
        incomingGeneration: Long = 0L,
        localGeneration: Long = 0L
    ): Boolean {
        if (incomingAccess.isNullOrBlank()) return false
        if (localAccess == null) return true
        if (incomingGeneration < localGeneration) return false
        if (localAccess == incomingAccess) return true
        return incomingGeneration > localGeneration
    }

    /** See [adoptedRotatingRefreshToken]. */
    fun adoptedRefreshToken(
        incomingAccess: String?,
        incomingRefresh: String?,
        incomingExpiresAt: Long,
        localAccess: String?,
        localRefresh: String?,
        localExpiresAt: Long
    ): String? = adoptedRotatingRefreshToken(
        incomingAccess = incomingAccess,
        incomingRefresh = incomingRefresh,
        incomingExpiresAt = incomingExpiresAt,
        localAccess = localAccess,
        localRefresh = localRefresh,
        localExpiresAt = localExpiresAt
    )
}

/**
 * Publish/apply rules for the AniList session blob.
 *
 * The shape is Kitsu's ([KitsuAuthRules]) minus the refresh half: AniList issues
 * NO refresh token, so the blob carries the access token, its `exp`-derived
 * deadline and the viewer id - and nothing else. A `needs_reconnect` verdict is
 * local to the device whose call failed and never travels (see the spec's F7);
 * a sibling reaches its own verdict when its own token expires.
 *
 * The one rule that must NOT be Kitsu's is the no-local case. Adopting an
 * already-expired AniList token installs a session that reports "connected"
 * while every call fails, with no refresh sibling to rescue it - the BingeCat
 * build-253 failure shape - so an expired incoming token with nothing local is
 * refused. An absent expiry (0) is still adopted, exactly like BingeCat's
 * exception, or a session from a build that could not read `exp` would be
 * dropped.
 */
internal object AniListAuthRules {

    /** Payload field marking a blank session as a deliberate sign-out. */
    const val SIGNED_OUT_FIELD = "signed_out"

    fun shouldPublish(
        accessToken: String?,
        signedOut: Boolean,
        needsReconnect: Boolean = false,
        expiresAtEpochMillis: Long = 0L,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean = when {
        accessToken.isNullOrBlank() -> signedOut
        needsReconnect -> false
        else -> expiresAtEpochMillis <= 0L || expiresAtEpochMillis > nowMs
    }

    fun clearsSession(accessToken: String?, signedOut: Boolean): Boolean =
        accessToken.isNullOrBlank() && signedOut

    /**
     * Whether a pulled session may replace the local one.
     *
     * Same token: yes. No local session: only when the incoming token is not
     * already expired (or carries no readable expiry). Different `viewer_id`
     * (both sides named): yes - a deliberate reconnect always wins. Otherwise
     * adopt unless the incoming session has expired and the local one has not.
     */
    fun shouldAdopt(
        incomingAccess: String?,
        incomingExpiresAt: Long,
        incomingAccountId: String?,
        localAccess: String?,
        localExpiresAt: Long,
        localAccountId: String?,
        nowMs: Long
    ): Boolean {
        if (incomingAccess.isNullOrBlank()) return false
        if (localAccess == null) {
            return incomingExpiresAt <= 0L || incomingExpiresAt > nowMs
        }
        if (localAccess == incomingAccess) return true
        if (
            !incomingAccountId.isNullOrBlank() &&
            !localAccountId.isNullOrBlank() &&
            incomingAccountId != localAccountId
        ) {
            return true
        }
        val incomingLive = incomingExpiresAt > nowMs
        val localLive = localExpiresAt > nowMs
        return incomingLive || !localLive
    }
}

/**
 * Merge rules for the per-profile BingeCat mapping row.
 *
 * The mapping (which BingeCat profile a KBStream profile reads) used to be
 * device-local on purpose: a mapping from another device would name a BingeCat
 * id that "may not even exist for this account". That rationale died with
 * [BingeCatAuthRules] - the session now follows the account, so a sibling is
 * signed into the SAME account and the id exists there. What did not die is the
 * rule that made the session safe: **never publish a blank**. A profile that
 * was never mapped has no mapping to share, and if it published its empty row
 * on every bulk push it would erase every sibling's mapping - the "Simkl
 * sign-in didn't sync" regression, repeated for the mapping.
 *
 * So the two rules are the session's, plus one the session does not need:
 *
 *  - **Publish only a mapping or a deliberate clear.** A tombstone is a blank
 *    with [CLEARED_FIELD]; only a deliberate unmap (the settings picker's
 *    clear, or `BingeCatRepository.disconnect()`) may write one.
 *  - **Only a tombstone clears a live local mapping.** A blank that is not
 *    tombstoned is "this device never mapped", and it can never blank a
 *    sibling.
 *  - **A newer choice wins.** Unlike the session - where a
 *    "different account must always win" test cannot be written - the mapping
 *    is a CHOICE, so "change the mapped profile on the TV and the phone follows"
 *    has to work while a stale in-flight row has to be refused. That is decided
 *    by the payload's `updatedAt` (the moment the mapping last CHANGED on the
 *    device that published it, not the moment it was pushed) against the local
 *    write stamp, and the applier records the stamp it adopted so an echo back
 *    to the sibling can never look newer than the choice it came from.
 *
 * A tombstone is adopted regardless of timestamps, exactly as
 * [BingeCatAuthRules.clearsSession] is: a deliberate clear is a person's
 * decision, clocks between two boxes are not comparable enough to let a
 * skew refuse it, and a mapping that lost a race is one re-select away. The one
 * thing a tombstone cannot do is clear a mapping that is not there - that would
 * record a marker this device then republishes forever.
 */
internal object BingeCatProfileMapRules {

    /** Payload field marking a blank mapping as a deliberate clear. */
    const val CLEARED_FIELD = "cleared"

    /** The mapped BingeCat profile id; 0 (or absent) when there is none. */
    const val PROFILE_ID_FIELD = "profile_id"

    /** Display-only name of the mapped profile. Never used to resolve anything. */
    const val PROFILE_NAME_FIELD = "profile_name"

    /** When the mapping last CHANGED on the publishing device. */
    const val UPDATED_AT_FIELD = "updatedAt"

    fun shouldPublish(mappedProfileId: Long?, cleared: Boolean): Boolean =
        (mappedProfileId != null && mappedProfileId > 0L) || cleared

    /** A blank row that means "unmapped on purpose", not "never mapped here". */
    fun clearsMapping(mappedProfileId: Long?, cleared: Boolean): Boolean =
        (mappedProfileId == null || mappedProfileId <= 0L) && cleared

    /**
     * Whether a pulled row may replace this device's mapping.
     *
     * [incomingUpdatedAt] is the pulled payload's `updatedAt` and
     * [localWrittenAt] is when THIS device's mapping last changed (0 when this
     * build has no record of a change - a mapping written by an older build,
     * which any pulled choice may then replace).
     */
    fun shouldApply(
        incomingProfileId: Long?,
        incomingCleared: Boolean,
        localProfileId: Long?,
        incomingUpdatedAt: Long,
        localWrittenAt: Long
    ): Boolean {
        // A tombstone clears a live local mapping and nothing else.
        if (incomingProfileId == null) return incomingCleared && localProfileId != null
        // Unmapped here: adopt the account's mapping.
        if (localProfileId == null) return true
        // Same choice: nothing to write (the name is display-only).
        if (localProfileId == incomingProfileId) return false
        // A different choice: only a NEWER one may replace a local mapping. A
        // re-select on either device is the recovery for a true conflict, which
        // is stated rather than silently resolved by whichever push landed last.
        return incomingUpdatedAt > localWrittenAt
    }
}

/**
 * Merge rules for the profile's OWN personal lists (create, rename, add,
 * remove, delete).
 *
 * These lists used to ride the library blob, which is whole-blob
 * last-write-wins against a stamp every My List write also moves. Two
 * consequences, both reported as "my lists don't sync": a list made on the TV
 * was dropped by the phone whose My List write was newer, and the phone's next
 * My List write republished its OLDER copy of the lists over the account's, so
 * the list disappeared again. A list is its own unit of edit - its name, its
 * rows, and its removal each touch one id - so the merge is per list, the way
 * display prefs are per key.
 *
 * The rules are the ones the mapping and session rows already use:
 *
 *  - **Never publish a blank.** A device with no lists and no tombstones has
 *    nothing to say, and publishing its empty row would erase the account's
 *    lists for every sibling.
 *  - **A newer edit of the SAME list wins.** `updatedAt` is when that list last
 *    changed on the device that published it (a rename, a row added or
 *    removed), never the moment of the push - a device that merely opened the
 *    app must not re-stamp an older copy over a sibling's newer one.
 *  - **A delete is a tombstone, and a tombstone wins.** Deleting a list is a
 *    person's decision and cannot be undone by an older copy arriving late;
 *    ids are never reused, so a tombstoned id can never be a list the viewer
 *    wants back (see [takesIncoming]).
 *  - **Absence is not a delete.** A list the payload does not mention is kept:
 *    the only thing that removes a list is its tombstone.
 */
internal object LocalListSyncRules {

    /** True when this profile has something to say about the account's lists. */
    fun shouldPublish(listCount: Int, tombstoneCount: Int): Boolean =
        listCount > 0 || tombstoneCount > 0

    /**
     * Whether a pulled copy of ONE list may replace the local one.
     *
     * [localUpdatedAt] is null when this device does not have the list at all,
     * which is the fresh-sibling case: adopt it. A tombstoned id is refused
     * outright - the deliberate delete outranks any copy that has not heard
     * about it yet.
     */
    fun takesIncoming(
        incomingUpdatedAt: Long,
        localUpdatedAt: Long?,
        tombstoned: Boolean
    ): Boolean {
        if (tombstoned) return false
        if (localUpdatedAt == null) return true
        return incomingUpdatedAt > localUpdatedAt
    }

    /**
     * The merged removal record: the newest delete per id from both sides.
     *
     * Kept per id rather than as one blob stamp, because a device that deleted
     * list 7 must not also be read as having said anything about list 9.
     */
    fun mergeTombstones(
        local: Map<Int, Long>,
        incoming: Map<Int, Long>
    ): Map<Int, Long> {
        if (incoming.isEmpty()) return local
        val merged = local.toMutableMap()
        incoming.forEach { (id, at) ->
            val existing = merged[id]
            if (existing == null || at > existing) merged[id] = at
        }
        return merged
    }
}

/**
 * Merge rules for the display-prefs blob.
 *
 * That blob used to be WHOLE-BLOB last-write-wins with a timestamp stamped at
 * PUSH time, while every device pushed all of its synced keys. So a device
 * whose only change was an unrelated toggle re-published its own (older) copy
 * of every other key with a brand-new timestamp — and the next device to pull
 * it reverted the other TV's newer language / subtitle / badge edits. That is
 * the "language and subtitles didn't sync" report, and it is also how the
 * eye-badge toggle could switch itself off on a device nobody had touched.
 *
 * Per-key edit timestamps fix it: the blob carries the time each key last
 * CHANGED locally, and the applier merges key by key instead of wholesale.
 */
internal object DisplayPrefsRules {

    /** Field holding the per-key edit timestamps inside the blob. */
    const val TIMESTAMPS_FIELD = "timestamps"

    const val UPDATED_AT_FIELD = "updatedAt"

    /** A remote key wins only when its edit is at least as new as the local one. */
    fun remoteWins(remoteTs: Long, localTs: Long): Boolean =
        remoteTs >= localTs

    /**
     * Whether this device has anything of its own to publish.
     *
     * [newestLocalEdit] is the newest value in the per-key timestamp map (0
     * when the device has no edit history), and [cloudUpdatedAt] is the
     * `updatedAt` of the account copy this device last adopted. A device
     * publishes only when it has an edit of its own NEWER than the cloud copy
     * it last adopted - the same rule [AddonsConfigRules] and [IptvConfigRules]
     * use - so an untouched device never re-seeds and an adopted value is never
     * echoed back.
     *
     * Without this gate the FIRST build on a fresh profile published a blob
     * stamped `updatedAt=now` with an EMPTY per-key timestamp map. The applier
     * reads each missing per-key stamp as `updatedAt`
     * (`remoteTimestamps[key] ?: fallbackTs`), so every default value on the
     * pusher won last-write-wins on each sibling and replaced that sibling's
     * customized display prefs with defaults - and the stamps it then adopted
     * stopped the victim pushing its own values back. This is the same wipe the
     * watched-overrides gate ([WatchedOverridesRules.shouldPublish]) closes.
     */
    fun shouldPublish(newestLocalEdit: Long, cloudUpdatedAt: Long): Boolean =
        newestLocalEdit > 0L && newestLocalEdit > cloudUpdatedAt

    /**
     * Timestamps after observing [current] values, given the [previous]
     * observation. Only keys whose value actually CHANGED are stamped, so an
     * unrelated edit cannot re-publish — and thereby clobber — another
     * device's newer edits to the same blob.
     *
     * [hadSnapshot] is false on the first build after an upgrade: with no
     * local edit history there is nothing to claim, so nothing is stamped and
     * the cloud's timestamps stay authoritative.
     */
    fun stampChanged(
        previous: Map<String, String>,
        current: Map<String, String>,
        timestamps: Map<String, Long>,
        now: Long,
        hadSnapshot: Boolean
    ): Map<String, Long> {
        if (!hadSnapshot) return timestamps

        val updated =
            timestamps.toMutableMap()

        current.forEach { (key, value) ->
            if (previous[key] != value) {
                updated[key] = now
            }
        }

        // A key that vanished locally (pref cleared) is an edit too, unless
        // it was already empty.
        previous.forEach { (key, value) ->
            if (key !in current && value.isNotEmpty()) {
                updated[key] = now
            }
        }

        return updated
    }

    /**
     * Blob-level timestamp: the newest local edit, or [now] when the device
     * has no edit history yet. Older builds only understand this field, so it
     * must stay meaningful ("when did anything here last change?" — NOT "when
     * did I last push?").
     */
    fun blobUpdatedAt(
        timestamps: Map<String, Long>,
        now: Long
    ): Long =
        timestamps.values.maxOrNull() ?: now
}

/**
 * The exact JSON payload written for a watch-history row.
 *
 * Extracted from [SupabaseSync.enqueueHistory] so the merge paths can rebuild
 * a local row's payload from its entity: the deterministic tie-break
 * ([historyRemoteWins]) compares those payloads, and a tie can only resolve to
 * the same winner on both devices if the rebuild is byte-for-byte the payload
 * the producing device pushed.
 */
internal object HistoryRowRules {

    const val UPDATED_AT_FIELD = "updatedAt"

    fun payload(entity: WatchHistoryEntity): JsonObject =
        buildJsonObject {
            put("id", entity.id)
            put("parentId", entity.parentId)
            put("type", entity.type)
            put("name", entity.name)
            entity.episodeTitle?.let { put("episodeTitle", it) }
            entity.overview?.let { put("overview", it) }
            entity.clearLogo?.let { put("clearLogo", it) }
            entity.backdropUrl?.let { put("backdropUrl", it) }
            entity.totalEpisodesInSeason?.let { put("totalEpisodesInSeason", it) }
            entity.poster?.let { put("poster", it) }
            entity.streamUrl?.let { put("streamUrl", it) }
            entity.season?.let { put("season", it) }
            entity.episode?.let { put("episode", it) }
            entity.episodeStreamId?.let { put("episodeStreamId", it) }
            put("positionMs", entity.positionMs)
            put("durationMs", entity.durationMs)
            put(UPDATED_AT_FIELD, entity.updatedAt)
            put("isCompleted", entity.isCompleted)
            entity.completedAt?.let { put("completedAt", it) }
            // Only when set, so an ordinary row's payload stays byte-identical
            // to what every build before v14 pushes (the merge tie-break
            // compares these payloads). A marker has to carry the flag or the
            // receiving device would count it as a real watch again.
            if (entity.markedWatched) put("markedWatched", true)
        }
}

/**
 * The exact JSON payload written for one `image_overrides` row, and the merge
 * rules that carry it between devices.
 *
 * The overrides used to live on the device that set them and nowhere else: the
 * long-press menu on a poster wrote the local `image_overrides` table, so a
 * still chosen on the Fire TV was still TMDB's on the Onn 4K Plus until the
 * viewer set it again there. The row travels as its own sync table
 * (`sync_image_overrides`) keyed by the table's own primary key - the composed
 * `"<tmdbId>:<type>:<screen>"` - so the cloud row and the local row are the
 * same row, and the two devices converge on one choice per (title, kind,
 * surface) exactly as the local table does.
 *
 * [UPDATED_AT_FIELD] is stamped at ENQUEUE time and is what the last-write-wins
 * merge compares, matching the other tables: two devices setting different
 * stills for the same (type, screen, tmdbId) leave the most recent choice, and
 * a pull can never walk a newer choice back.
 *
 * A reset ("Reset to default") is a row carrying [DELETED_AT_FIELD] instead of
 * an image - the same tombstone shape the history table uses, and for the same
 * reason: a row deleted only locally is invisible to a sibling, which still
 * holds its copy, so a real delete would leave the other device drawing the
 * still the viewer just asked to be rid of.
 */
internal object ImageOverrideRowRules {

    const val UPDATED_AT_FIELD = "updatedAt"

    /** Payload field that marks a row as a deletion tombstone (epoch ms). */
    const val DELETED_AT_FIELD = "deletedAt"

    /**
     * The wire payload for one choice. [updatedAt] is the enqueue-time stamp
     * the merge compares: the local table carries no timestamp of its own -
     * it is one row per surface, replaced in place - so the field only exists
     * on the wire and is never re-derived on the receiving side.
     */
    fun payload(entity: ImageOverrideEntity, updatedAt: Long): JsonObject =
        buildJsonObject {
            put("key", entity.key)
            put("tmdbId", entity.tmdbId)
            put("type", entity.type)
            put("screen", entity.screen)
            // Fanart rows leave imagePath empty: an older client rejects a
            // blank path and skips the row instead of building a broken TMDB
            // URL from a remote URL.
            put("imagePath", entity.imagePath)
            put("source", entity.source)
            entity.remoteUrl?.let { put("remoteUrl", it) }
            put(UPDATED_AT_FIELD, updatedAt)
        }

    /** The stamp a pulled or queued row was written with (0 when absent). */
    fun updatedAt(payload: JsonObject): Long =
        (payload[UPDATED_AT_FIELD] as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L

    /** The payload written in place of a reset row. */
    fun tombstone(key: String, deletedAt: Long): JsonObject =
        buildJsonObject {
            put("key", key)
            put(DELETED_AT_FIELD, deletedAt)
            put(UPDATED_AT_FIELD, deletedAt)
        }

    fun deletedAt(payload: JsonObject): Long? =
        (payload[DELETED_AT_FIELD] as? JsonPrimitive)?.content?.toLongOrNull()

    fun isTombstone(payload: JsonObject): Boolean = deletedAt(payload) != null

    /**
     * The entity a pulled row carries, or null when it is not a usable choice
     * (a tombstone, or a payload without the fields the local row needs).
     *
     * [key] is the row's identity as the caller read it out of the key COLUMN,
     * and it wins over the copy inside the payload: that column is what the
     * cloud row is keyed by, so a payload whose `key` field disagreed with it
     * would otherwise write the choice under a second primary key.
     */
    fun entity(key: String, payload: JsonObject): ImageOverrideEntity? {
        if (isTombstone(payload)) return null
        val rowKey = key.takeIf { it.isNotBlank() }
            ?: (payload["key"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
            ?: return null
        val tmdbId = (payload["tmdbId"] as? JsonPrimitive)?.content?.toIntOrNull() ?: return null
        val type = (payload["type"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
            ?: return null
        val screen = (payload["screen"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
            ?: return null
        val source = (payload["source"] as? JsonPrimitive)?.content
            ?.takeIf { it.isNotBlank() } ?: ImageOverrides.SOURCE_TMDB
        val imagePath = (payload["imagePath"] as? JsonPrimitive)?.content.orEmpty()
        val remoteUrl = (payload["remoteUrl"] as? JsonPrimitive)?.content
            ?.takeIf { it.isNotBlank() }
        if (source != ImageOverrides.SOURCE_TMDB && source != ImageOverrides.SOURCE_FANART) return null
        if (source == ImageOverrides.SOURCE_FANART) {
            remoteUrl ?: return null
        } else if (imagePath.isBlank()) {
            return null
        }
        return ImageOverrideEntity(
            key = rowKey,
            tmdbId = tmdbId,
            type = type,
            screen = screen,
            imagePath = if (source == ImageOverrides.SOURCE_FANART) "" else imagePath,
            source = source,
            remoteUrl = if (source == ImageOverrides.SOURCE_FANART) remoteUrl else null
        )
    }
}

/**
 * Deletion tombstones for watch-history rows.
 *
 * A local delete used to hard-DELETE the cloud row (fire-and-forget). The
 * deletion was then invisible to the merge: a DELETED local row has no
 * timestamp, so any surviving cloud copy won [remoteWins] and came straight
 * back on the next pull or realtime event; a sibling device that still held the
 * row re-uploaded it on its next full push; and realtime dropped the DELETE
 * event entirely. That is the "deleted items resurrect" report.
 *
 * A tombstone makes the delete a first-class, NEWER write instead of the
 * absence of one. Wire shape: the SAME cloud row (same item_id), with its
 * payload replaced by a deletion marker carrying `deletedAt` (epoch ms) — and
 * [HistoryRowRules.UPDATED_AT_FIELD] set to that same instant, so every
 * existing last-write-wins comparison already treats the tombstone as the
 * newest write. No schema change is needed: the marker lives inside the JSON
 * payload, so it rides the outbox, the pull, and realtime unchanged — and a
 * tombstone arrives as an INSERT/UPDATE, which the realtime applier already
 * handles.
 */
internal object HistoryTombstoneRules {

    /** Payload field that marks a row as a deletion tombstone (epoch ms). */
    const val DELETED_AT_FIELD = "deletedAt"

    /** Batch I5: the same retention horizon for history tombstones. */
    const val RETENTION_MS = TombstoneHorizon.RETENTION_MS

    fun isExpiredTombstone(
        payload: JsonObject,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val at = deletedAt(payload) ?: return false
        return TombstoneHorizon.isExpired(at, nowMs, RETENTION_MS)
    }

    /** Drop expired tombstones from a keyed set; live rows are never dropped. */
    fun pruneExpiredTombstones(
        payloads: Map<String, JsonObject>,
        nowMs: Long = System.currentTimeMillis()
    ): Map<String, JsonObject> =
        payloads.filterValues { !isExpiredTombstone(it, nowMs) }

    fun pruneTombstones(
        payloads: Map<String, JsonObject>,
        nowMs: Long = System.currentTimeMillis()
    ): Map<String, JsonObject> = pruneExpiredTombstones(payloads, nowMs)

    fun isExpiredTombstone(
        deletedAtMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean = TombstoneHorizon.isExpired(deletedAtMs, nowMs, RETENTION_MS)

    /** Batch I4: future-skew window shared with Sync E's profile clamp. */
    const val MAX_FUTURE_SKEW_MS = ProfileStampRules.MAX_FUTURE_SKEW_MS

    /** Clamp a wall-clock stamp into the trusted window (Sync E rule consumed). */
    fun clampStamp(stampMs: Long, nowMs: Long = System.currentTimeMillis()): Long =
        ProfileStampRules.sanitize(stampMs, nowMs)

    fun isFutureStamp(stampMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean =
        stampMs > nowMs + MAX_FUTURE_SKEW_MS

    fun isTombstone(payload: JsonObject): Boolean = deletedAt(payload) != null

    /** Epoch ms the row was deleted at, or null for a live row. */
    fun deletedAt(payload: JsonObject): Long? =
        (payload[DELETED_AT_FIELD] as? JsonPrimitive)?.content?.toLongOrNull()

    /** The payload written in place of a deleted row. */
    fun tombstone(id: String, deletedAt: Long): JsonObject =
        buildJsonObject {
            put("id", id)
            put(DELETED_AT_FIELD, deletedAt)
            put(HistoryRowRules.UPDATED_AT_FIELD, deletedAt)
        }

    /**
     * Whether a pulled tombstone removes the local row. It carries its own
     * write stamp, so it only wins over a row at least as old — a resume
     * position recorded AFTER the delete (the same title played again) is
     * genuinely newer and must survive.
     */
    fun tombstoneWins(
        tombstoneUpdatedAt: Long,
        localUpdatedAt: Long,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean = remoteWins(
        clampStamp(tombstoneUpdatedAt, nowMs),
        clampStamp(localUpdatedAt, nowMs)
    )

    /**
     * Whether this device may re-publish [localUpdatedAt] for a row whose cloud
     * copy is the tombstone written at [cloudDeletedAt]. Only a genuinely
     * NEWER local write may: re-uploading the row the user deleted is exactly
     * the resurrection being fixed.
     */
    fun shouldPublishOverTombstone(
        localUpdatedAt: Long,
        cloudDeletedAt: Long,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        // A fast-clock sibling's future stamp is untrusted: it can never
        // resurrect a delete. A legitimate slow-clock edit carries an ordinary
        // past stamp and wins only when it is genuinely newer than the delete.
        if (isFutureStamp(localUpdatedAt, nowMs)) return false
        return clampStamp(localUpdatedAt, nowMs) > clampStamp(cloudDeletedAt, nowMs)
    }

    /**
     * The deterministic tie token for one history payload, compared only when
     * two writes carry the same `updatedAt` (see [historyRemoteWins]).
     *
     * A tombstone always outranks a live row at the same stamp: the token is
     * prefixed with `~` (0x7E), which sorts after the `{` a JSON payload
     * starts with, so an exact-millisecond collision can never resurrect a
     * deleted title. Otherwise the payload's own text is the token, which
     * every device computes identically for the same row, so both devices
     * pick the SAME winner and converge.
     */
    fun mergeToken(payload: JsonObject): String =
        deletedAt(payload)?.let { at -> "~tombstone:$at" } ?: payload.toString()
}

/**
 * Rules for the ACCOUNT-SCOPED staging of deletes made while SIGNED OUT (see
 * [SyncDeferredDeletes]).
 *
 * A delete made while signed out cannot be enqueued in the ordinary outbox —
 * that is cleared on sign-out so a queued write never lands under the wrong
 * account. It is staged instead, tagged with the account it belongs to, and
 * replayed only when THAT account signs back in. The account identity the app
 * already persists is the email, so it is normalized here (trimmed, lowercased)
 * so a case/whitespace difference between sign-in and the stored id cannot make
 * a delete replay under the wrong account or fail to replay under the right one.
 */
internal object DeferredDeleteRules {

    /** Normalized account id, or null when there is nothing to attribute to. */
    fun normalizeAccount(raw: String?): String? =
        raw?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    /** Stable identity of one staged delete (dedupe on re-stage). */
    fun id(accountId: String, table: String, keyColumn: String, key: String): String =
        "$accountId|$table|$keyColumn|$key"

    /**
     * True when a delete staged under [stagedAccountId] may replay because
     * [signingInAccount] is that same account. Both sides normalized; a blank
     * signing-in account replays nothing.
     */
    fun mayReplay(stagedAccountId: String, signingInAccount: String?): Boolean {
        val target = normalizeAccount(signingInAccount) ?: return false
        return normalizeAccount(stagedAccountId) == target
    }

    /**
     * Every identity one account is known by, normalized and de-duplicated:
     * the Supabase user id and the account email.
     *
     * A staged delete is tagged with whichever identity the device knew at the
     * time. The user id is preferred (it survives an email change) and is what
     * new stages carry, but an entry staged by a build that only had the email
     * must still replay - so matching is against the WHOLE set, not one string.
     * Without this, changing the account's email stranded every delete staged
     * under the old form: it never replayed, and the rows it was meant to
     * delete simply came back on the next pull (SD-5).
     */
    fun identities(accountId: String?, email: String?): Set<String> = buildSet {
        listOf(accountId, email).forEach { raw ->
            normalizeAccount(raw)?.let { add(it) }
        }
    }
}

/**
 * Publish/read rules for the watched-marker table (`sync_watched_status`),
 * the table behind the poster checkmark and the eye badge.
 *
 * Two halves were missing and each one alone breaks the eye badge:
 *  - the PUSH payload only carried [WATCHED_FIELD], so a row that this
 *    device had resolved as "started but not finished" traveled without its
 *    eye flag and arrived looking like a plain un-watched title, and
 *  - the PULL/apply paths built the entity without the flag at all, so the
 *    default (false) landed in the receiving profile's cache — where the
 *    merge treats that row's timestamp as fresh and stops re-resolving the
 *    key for the whole cache TTL. One sync was enough to hide the eye badge
 *    on the other TV for hours, which is the "no eye badges here, checkmarks
 *    there" report.
 *
 * [shouldPublish] then keeps the table deliberate: the bulk push streams
 * EVERY local row, and the overwhelming majority are this device's DERIVED
 * "nothing watched here" answers (one per preloaded rail item). Publishing
 * those stamps a brand-new timestamp on the same key in the cloud, so a
 * sibling device's correct checkmark/eye badge loses the last-write-wins
 * race to a negative it never asked about. Only rows carrying a marker are
 * published; a deliberate "Mark as Unwatched" still syncs, because
 * WatchedStatusRepository enqueues its tombstone at the moment of the action
 * rather than relying on this bulk pass.
 */
internal object WatchedMarkerRules {

    const val WATCHED_FIELD = "isWatched"
    const val PARTIAL_FIELD = "isPartiallyWatched"

    /** Both badge flags of one row. */
    data class Markers(
        val isWatched: Boolean,
        val isPartiallyWatched: Boolean
    )

    /** True when this row is a marker worth sending to the account's devices. */
    fun shouldPublish(isWatched: Boolean, isPartiallyWatched: Boolean): Boolean =
        isWatched || isPartiallyWatched

    /**
     * True when the local marker may overwrite the account's copy.
     *
     * Publishing is conditional because a device only knows what it last
     * pulled: a TV still holding "started, unfinished" (t1) would otherwise
     * overwrite its sibling's "finished" (t2 > t1) in the cloud, and the two
     * would then ignore each other forever — the cloud row had regressed to the
     * older marker, so neither side saw anything newer to adopt. An absent
     * cloud row (fresh account, or this device pushing first) always publishes.
     */
    fun shouldPush(localUpdatedAt: Long, cloudUpdatedAt: Long?): Boolean =
        localUpdatedAt > (cloudUpdatedAt ?: 0L)

    /** The exact payload written for one entity (field names are wire format). */
    fun payload(
        key: String,
        imdbId: String,
        mediaType: String,
        isWatched: Boolean,
        isPartiallyWatched: Boolean,
        updatedAt: Long
    ): JsonObject =
        JsonObject(
            mapOf(
                "key" to JsonPrimitive(key),
                "imdbId" to JsonPrimitive(imdbId),
                "mediaType" to JsonPrimitive(mediaType),
                WATCHED_FIELD to JsonPrimitive(isWatched),
                PARTIAL_FIELD to JsonPrimitive(isPartiallyWatched),
                "updatedAt" to JsonPrimitive(updatedAt)
            )
        )

    /**
     * Reads both flags back out of a row payload. A row written by an older
     * build has no [PARTIAL_FIELD] and reads as false — the same thing those
     * builds meant, and the next resolution of that key repaints it.
     */
    fun read(payload: JsonObject): Markers =
        Markers(
            isWatched = flag(payload, WATCHED_FIELD),
            isPartiallyWatched = flag(payload, PARTIAL_FIELD)
        )

    private fun flag(payload: JsonObject, key: String): Boolean =
        (payload[key] as? JsonPrimitive)
            ?.content
            ?.toBooleanStrictOrNull()
            ?: false
}

/**
 * One remote marker row merged into the local cache: null when the remote copy
 * does not win (an older row, or a payload without a usable timestamp),
 * otherwise the row to store.
 *
 * This is the ONLY place a marker row is turned into a cached entity, shared by
 * the pull path and the realtime applier, so the two can never disagree about
 * which flags travel. Both do: a variant that read `isWatched` alone silently
 * dropped the eye badge on the receiving device (see [WatchedMarkerRules]).
 */
internal fun watchedMarkerRow(
    key: String,
    remote: JsonObject,
    localUpdatedAt: Long
): WatchedStatusEntity? {
    val remoteUpdated = remote["updatedAt"]?.jsonPrimitive?.content?.toLongOrNull() ?: return null
    if (!remoteWins(remoteUpdated, localUpdatedAt)) return null
    val markers = WatchedMarkerRules.read(remote)
    return WatchedStatusEntity(
        key = key,
        imdbId = remote["imdbId"]?.jsonPrimitive?.content ?: "",
        mediaType = remote["mediaType"]?.jsonPrimitive?.content ?: "movie",
        isWatched = markers.isWatched,
        isPartiallyWatched = markers.isPartiallyWatched,
        updatedAt = remoteUpdated
    )
}

/**
 * Detects rows that a mid-flight profile switch stamped under the WRONG
 * profile scope (the phantom watched markers / continue-watching cards).
 *
 * Signature: the same item exists under two profile scopes of one account
 * with the SAME payload — or the same payload timestamp. That is the
 * push-race fingerprint (one local write duplicated into a second scope).
 * Two profiles genuinely watching the same title produce different
 * timestamps, because they are different playback sessions.
 */
internal object PoisonDetector {

    /** Minimal view of a cloud row: its stored key plus the raw payload. */
    data class Row(val storedKey: String, val payload: JsonObject)

    private fun fieldStr(payload: JsonObject, key: String): String? =
        (payload[key] as? JsonPrimitive)?.content

    private fun fieldLng(payload: JsonObject, key: String): Long? =
        fieldStr(payload, key)?.toLongOrNull()

    private fun fieldInt(payload: JsonObject, key: String): Int? =
        fieldStr(payload, key)?.toIntOrNull()

    private fun fieldBool(payload: JsonObject, key: String): Boolean? =
        fieldStr(payload, key)?.toBooleanStrictOrNull()

    /**
     * @param rows every row of the table for this account
     * @param profileOrder profile ids, oldest first (earliest createdAt)
     * @param localPids profiles that exist on THIS device — only those can
     *        have been poisoned locally, and a profile created on another
     *        device must never have its rows touched
     * @return stored keys whose rows should be deleted
     */
    fun crossScopeDuplicates(
        rows: List<Row>,
        profileOrder: List<String>,
        localPids: Set<String>
    ): List<String> = crossScopeDuplicates(rows, profileOrder, localPids, ::sameWrite)

    /**
     * Same scan with a caller-supplied identity rule. History rows pass
     * [sameHistoryWrite], which also pairs two payloads that describe the
     * SAME playback but carry different write stamps — the drift that left
     * those rows unpairable and kept resurrecting the phantom markers.
     */
    fun crossScopeDuplicates(
        rows: List<Row>,
        profileOrder: List<String>,
        localPids: Set<String>,
        matches: (JsonObject, JsonObject) -> Boolean
    ): List<String> {
        val byItem = LinkedHashMap<String, MutableList<Row>>()
        for (row in rows) {
            val pid = SyncKeys.scopeOf(row.storedKey) ?: continue // legacy: not attributable
            if (pid !in localPids) continue
            byItem.getOrPut(SyncKeys.unscoped(row.storedKey)) { mutableListOf() }.add(row)
        }

        val doomed = mutableListOf<String>()
        for ((_, group) in byItem) {
            if (group.size < 2) continue
            val owner = profileOrder
                .firstNotNullOfOrNull { pid ->
                    group.firstOrNull { SyncKeys.scopeOf(it.storedKey) == pid }
                } ?: continue
            for (row in group) {
                if (row === owner || row.storedKey == owner.storedKey) continue
                if (matches(owner.payload, row.payload)) doomed.add(row.storedKey)
            }
        }
        return doomed
    }

    /**
     * True when two payloads came from the same local write: identical
     * content, or an identical `updatedAt` (payload fields can differ by app
     * version, the timestamp cannot by accident).
     */
    fun sameWrite(a: JsonObject, b: JsonObject): Boolean {
        if (a == b) return true
        val ta = timestampOf(a) ?: return false
        return ta == timestampOf(b)
    }

    fun timestampOf(payload: JsonObject): Long? =
        (payload["updatedAt"] as? JsonPrimitive)?.content?.toLongOrNull()

    /**
     * Identity rule for HISTORY rows: the strict [sameWrite] plus the case
     * that matters here — two rows describing the same playback (same
     * episode, same position, same duration, same completion) from the SAME
     * source. A copy carries its original's stream URL verbatim however many
     * times it has been re-stamped on the way, whereas two profiles watching
     * the same episode resolved their own stream and stopped at their own
     * position.
     */
    fun sameHistoryWrite(a: JsonObject, b: JsonObject): Boolean {
        if (sameWrite(a, b)) return true
        // Both sides are handed the same placeholder key: the item is already
        // equal by construction here, so only the playback is being compared.
        val wa = writeOf(ITEM_PLACEHOLDER, a) ?: return false
        val wb = writeOf(ITEM_PLACEHOLDER, b) ?: return false
        return samePlayback(wa, wb)
    }

    /** An item id that cannot collide with a real scoped key. */
    private const val ITEM_PLACEHOLDER = "item"

    /**
     * One watch-history write: the row id (item-based, so the same
     * title/episode has the same id in every profile), its write stamp, and
     * the playback it records.
     *
     * The playback fields are nullable so a payload written by an older app
     * version (or a legacy row) simply cannot content-match instead of
     * matching by accidental default.
     */
    data class LocalWrite(
        val id: String,
        val updatedAt: Long,
        val parentId: String? = null,
        val season: Int? = null,
        val episode: Int? = null,
        val positionMs: Long? = null,
        val durationMs: Long? = null,
        val isCompleted: Boolean? = null,
        val streamUrl: String? = null
    )

    /** A cloud history row's payload as a comparable write. */
    fun writeOf(storedKey: String, payload: JsonObject): LocalWrite? =
        LocalWrite(
            id = SyncKeys.unscoped(storedKey),
            updatedAt = timestampOf(payload) ?: 0L,
            parentId = fieldStr(payload, "parentId"),
            season = fieldInt(payload, "season"),
            episode = fieldInt(payload, "episode"),
            positionMs = fieldLng(payload, "positionMs"),
            durationMs = fieldLng(payload, "durationMs"),
            isCompleted = fieldBool(payload, "isCompleted"),
            streamUrl = fieldStr(payload, "streamUrl")
        )

    /**
     * True when two rows are the same playback:
     *
     *  - the full playback content matches and both name the same source
     *    (stream URL), which no second viewing can reproduce by accident; or
     *  - the write stamps match — the original, stamp-only fingerprint.
     *
     * Deliberately NOT enough on its own: identical content with two
     * DIFFERENT sources, which is what two profiles genuinely playing the
     * same episode looks like.
     */
    fun samePlayback(a: LocalWrite, b: LocalWrite): Boolean {
        if (a.id != b.id) return false
        val contentMatches =
            a.parentId != null && a.parentId == b.parentId &&
                a.season != null && a.season == b.season &&
                a.episode != null && a.episode == b.episode &&
                a.positionMs != null && a.positionMs == b.positionMs &&
                a.durationMs != null && a.durationMs == b.durationMs &&
                a.isCompleted != null && a.isCompleted == b.isCompleted
        if (contentMatches) {
            val sa = a.streamUrl?.trim().orEmpty()
            val sb = b.streamUrl?.trim().orEmpty()
            if (sa.isNotEmpty() && sa == sb) return true
        }
        return a.updatedAt > 0L && a.updatedAt == b.updatedAt
    }

    /**
     * Local counterpart of [crossScopeDuplicates].
     *
     * The cloud pass can only pair scopes it can still SEE. The earlier sweep
     * deletes the poisoned CLOUD row on whichever device runs it first, so on
     * the other device the surviving local copy has no cloud twin left and is
     * never cleaned — and because the eye badge is re-derived from that local
     * resume row, clearing the derived caches doesn't help either: the phantom
     * markers come straight back. Comparing the profile databases ON THIS
     * DEVICE catches exactly that leftover.
     *
     * A row is doomed when a NEWER profile holds the same write as an OLDER
     * one: same row id AND same `updatedAt` (the same playback cannot land in
     * two profiles in the same millisecond). The oldest profile keeps its row,
     * and a genuinely separate watch of the same title on another profile
     * carries its own timestamp, so it is never touched.
     *
     * @param perProfile profile id to its local rows, oldest profile first
     * @return (profileId, rowId) pairs to delete
     */
    fun localHistoryDuplicates(
        perProfile: List<Pair<String, List<LocalWrite>>>
    ): List<Pair<String, String>> {
        // Grouped by ITEM, not by the exact write: the copy may have been
        // re-stamped on its way into the newer profile, which is precisely
        // why the stamp-only fingerprint missed it. [samePlayback] does the
        // deciding, so a re-stamped copy is still attributed while a genuine
        // second viewing (own position, own source) never is.
        val byId = LinkedHashMap<String, MutableList<Pair<String, LocalWrite>>>()
        for ((pid, rows) in perProfile) {
            for (row in rows) {
                byId.getOrPut(row.id) { mutableListOf() }.add(pid to row)
            }
        }

        val doomed = mutableListOf<Pair<String, String>>()
        for ((id, holders) in byId) {
            if (holders.size < 2) continue
            for (index in 1 until holders.size) {
                val (pid, row) = holders[index]
                // holders follow the caller's oldest-first order, so only an
                // EARLIER profile can own the write this row copied.
                val copied = holders.subList(0, index).any { (_, other) ->
                    samePlayback(other, row)
                }
                if (copied) doomed.add(pid to id)
            }
        }
        return doomed
    }

    /**
     * Local rows that are copies of an OLDER profile's CLOUD row — the same
     * write witnessed on one side by a local database row and on the other by
     * a cloud row.
     *
     * This is the [localHistoryDuplicates] blind spot. The race applied a bulk
     * pull's rows to whichever database the captured Room instance resolved to
     * after a switch, so profile A's pulled rows could land in profile B's
     * database without ever being written to A's — there is then no local row
     * to pair with, but A's copy is still in the cloud, because that is where
     * the pull read it from.
     *
     * @param cloudRows every history row for this account (scoped keys)
     * @param perProfile profile id to its local rows, oldest profile first
     * @param profileOrder profile ids, oldest first (earliest createdAt)
     * @return (profileId, rowId) pairs to delete — locally, and under that
     *         profile's scope in the cloud
     */
    fun localCopiesOfOlderScopes(
        cloudRows: List<Row>,
        perProfile: List<Pair<String, List<LocalWrite>>>,
        profileOrder: List<String>
    ): List<Pair<String, String>> {
        val rank = profileOrder.withIndex().associate { (index, pid) -> pid to index }

        val cloudById = HashMap<String, MutableList<Pair<Int, LocalWrite>>>()
        for (row in cloudRows) {
            val pid = SyncKeys.scopeOf(row.storedKey) ?: continue
            val write = writeOf(row.storedKey, row.payload) ?: continue
            cloudById.getOrPut(write.id) { mutableListOf() }
                .add((rank[pid] ?: Int.MAX_VALUE) to write)
        }

        val doomed = mutableListOf<Pair<String, String>>()
        for ((pid, rows) in perProfile) {
            val myRank = rank[pid] ?: continue
            for (row in rows) {
                val holders = cloudById[row.id] ?: continue
                // This profile's own cloud row is just this row, synced —
                // only a strictly OLDER profile owning the same playback
                // makes the local row a copy of it.
                val copied = holders.any { (heldRank, held) ->
                    heldRank < myRank && samePlayback(row, held)
                }
                if (copied) doomed.add(pid to row.id)
            }
        }
        return doomed
    }

    /**
     * The exact mirror of [localCopiesOfOlderScopes]: CLOUD rows that record
     * an OLDER profile's LOCAL row.
     *
     * This is the gap that survives every other rule. On the device that runs
     * the sweep second the poisoned cloud row is already gone (the first
     * device deleted it) AND the poisoned local row may be gone too, so the
     * newer profile is left holding nothing but a cloud row whose only
     * witness — the older profile's own row — is local. Without this, that
     * row re-downloads on the next pull and re-draws the phantom markers no
     * matter how many times the derived caches are wiped.
     *
     * @param cloudRows every history row for this account (scoped keys)
     * @param perProfile profile id to its local rows, oldest profile first
     * @param profileOrder profile ids, oldest first (earliest createdAt)
     * @return (profileId, rowId) pairs to delete — the cloud row under that
     *         profile's scope, and its local copy if one exists
     */
    fun cloudCopiesOfOlderLocalWitnesses(
        cloudRows: List<Row>,
        perProfile: List<Pair<String, List<LocalWrite>>>,
        profileOrder: List<String>
    ): List<Pair<String, String>> {
        val rank = profileOrder.withIndex().associate { (index, pid) -> pid to index }

        val localById = HashMap<String, MutableList<Pair<Int, LocalWrite>>>()
        for ((pid, rows) in perProfile) {
            val myRank = rank[pid] ?: continue
            for (row in rows) {
                localById.getOrPut(row.id) { mutableListOf() }.add(myRank to row)
            }
        }

        val doomed = mutableListOf<Pair<String, String>>()
        for (row in cloudRows) {
            val pid = SyncKeys.scopeOf(row.storedKey) ?: continue
            val myRank = rank[pid] ?: continue
            val write = writeOf(row.storedKey, row.payload) ?: continue
            val witnesses = localById[write.id] ?: continue
            val copied = witnesses.any { (heldRank, held) ->
                heldRank < myRank && samePlayback(held, write)
            }
            if (copied) doomed.add(pid to write.id)
        }
        return doomed
    }

    /**
     * Watched-override sets that are an exact copy of an EARLIER profile's
     * set. Overrides sync as a full-replace blob, so the same race that
     * duplicated rows also copied one profile's whole set onto another. Only
     * exact duplicates of a non-empty set qualify — a genuinely different set
     * (the user marked different titles) is never touched.
     *
     * @param sets profile id to its override keys, oldest profile first
     * @return profile ids whose local set (and cloud blob) should be cleared
     */
    /**
     * Watched-marker rows that only existed because of a history row the
     * sweep just PROVED was a cross-profile copy, and that have no local
     * viewing evidence left under that profile.
     *
     * The eye badge renders from this marker row, and the marker row comes
     * back on every pull — so removing the copied history row is not enough
     * on its own: the marker that was derived from it has to go too, or the
     * phantom badge is re-drawn moments later and the cleanup looks like it
     * did nothing.
     *
     * Only ever a PARTIAL-ONLY marker (eye badge, no checkmark): a watched
     * marker is never touched, and a marker a tracker genuinely backs is
     * re-derived from that tracker and re-published, so this cannot take a
     * badge away from a profile that really started the show.
     *
     * @param watchedRows every watched-marker row for this account
     * @param orphanedParents profile id to the parent item ids whose last
     *        local evidence was just deleted
     * @param localPids profiles that exist on THIS device
     * @return stored keys to delete
     */
    fun orphanedPartialMarkers(
        watchedRows: List<Row>,
        orphanedParents: Map<String, Set<String>>,
        localPids: Set<String>
    ): List<String> {
        if (orphanedParents.isEmpty()) return emptyList()
        return watchedRows.mapNotNull { row ->
            val pid = SyncKeys.scopeOf(row.storedKey) ?: return@mapNotNull null
            if (pid !in localPids) return@mapNotNull null
            val parents = orphanedParents[pid] ?: return@mapNotNull null
            val imdb = fieldStr(row.payload, "imdbId")?.trim().orEmpty()
            if (imdb.isEmpty()) return@mapNotNull null
            if (parents.none { parentMatches(it, imdb) }) return@mapNotNull null
            val watched = fieldBool(row.payload, "isWatched") ?: false
            val partial = fieldBool(row.payload, "isPartiallyWatched") ?: false
            if (watched || !partial) return@mapNotNull null
            row.storedKey
        }
    }

    /**
     * EVERY eye-badge marker under [profileId]'s scope: a partial-only row
     * (started-but-unfinished with no completed flag).
     *
     * Deliberately attribution-FREE and scope-limited. The cleanup built on
     * [orphanedPartialMarkers] has to prove a row is a copy before touching it,
     * which leaves the one case nothing can prove — a phantom marker whose
     * twin was already deleted on another device, so no rule can pair it. This
     * is the list the user-triggered reset uses instead: it does not matter
     * WHICH of these are phantoms, because the user asked for the eye badges of
     * this profile to go away.
     */
    fun partialMarkersForScope(watchedRows: List<Row>, profileId: String): List<String> =
        watchedRows.mapNotNull { row ->
            if (!SyncKeys.matchesProfile(row.storedKey, profileId)) return@mapNotNull null
            val watched =
                fieldBool(row.payload, WatchedMarkerRules.WATCHED_FIELD) ?: false
            val partial =
                fieldBool(row.payload, WatchedMarkerRules.PARTIAL_FIELD) ?: false
            // A completed row is a checkmark, not an eye badge, and is never
            // part of this cleanup.
            if (watched || !partial) return@mapNotNull null
            row.storedKey
        }

    /**
     * True when a history row's parent id names the same title as a marker
     * row's imdb id. Tolerant on purpose: history rows store the parent as it
     * was resolved (often the bare IMDb id, sometimes prefixed), a mismatch
     * merely means the marker is left alone.
     */
    private fun parentMatches(parentId: String, imdb: String): Boolean {
        val parent = parentId.trim()
        if (parent.equals(imdb, ignoreCase = true)) return true
        if (parent.substringAfter("::", "").equals(imdb, ignoreCase = true)) return true
        if (parent.substringAfterLast(":").equals(imdb, ignoreCase = true)) return true
        return false
    }

    fun duplicateOverrideOwners(sets: List<Pair<String, Set<String>>>): List<String> {
        val duplicates = mutableListOf<String>()
        for (index in sets.indices) {
            val (_, keys) = sets[index]
            if (keys.isEmpty()) continue
            val copied = sets.take(index).any { (_, earlier) -> earlier == keys }
            if (copied) duplicates.add(sets[index].first)
        }
        return duplicates
    }
}

/**
 * Merge rules for the addons sync blob (`sync_prefs` key "addons").
 *
 * That blob carries the whole `installed_addons_json`, which is where the
 * user's per-catalog settings live: the GLOBAL catalog order, each catalog's
 * display-name override, and each catalog's Home visibility. It used to be
 * WHOLE-BLOB last-write-wins with the timestamp stamped at PUSH time, and the
 * applier replaced the local list unconditionally. So a device that was not
 * set up like its sibling — a second TV signed in fresh, whose catalogs still
 * sat in the manifest's default order — re-published that default order with a
 * brand-new timestamp, and the next device to pull it silently adopted the
 * messed-up order. That is the "catalog naming/ordering/hiding doesn't sync,
 * and the second device pushed its order onto my good one" report.
 *
 * The fix follows the display-prefs pattern, lifted to the whole blob:
 *  - the published timestamp is when the CONFIGURATION last changed locally,
 *    not when it was pushed,
 *  - a device only publishes when its configuration is newer than the account
 *    copy it last adopted, so an untouched device never re-seeds the cloud,
 *  - the applier adopts the remote blob only when it is strictly newer than
 *    the local configuration, and demotes its own stamp to the adopted one so
 *    the same blob is not echoed straight back,
 *  - a device whose configuration has never been deliberately changed (only
 *    the built-in default catalogs, in their default order) has no opinion and
 *    is never allowed to claim an edit — this is what makes the guarantee
 *    "a fresh second device cannot overwrite a configured first device" hold
 *    even if it pushes before it has pulled.
 */
internal object AddonsConfigRules {

    /** Payload field holding when this device's configuration last changed. */
    const val CONFIG_EDITED_AT_FIELD = "configEditedAt"

    /** A remote configuration wins only when its edit is strictly newer. */
    fun remoteConfigWins(remoteEditedAt: Long, localEditedAt: Long): Boolean =
        remoteEditedAt > localEditedAt

    /** A device publishes only when its configuration out-runs the cloud copy. */
    fun shouldPublish(localEditedAt: Long, cloudEditedAt: Long): Boolean =
        localEditedAt > cloudEditedAt

    /**
     * One catalog's sync-relevant settings. [userHidden] is deliberately NOT
     * the raw Home visibility: many addons ship catalogs hidden by design
     * (director rails, search placeholders), so only a catalog the USER hid
     * away from its manifest default counts as a configuration.
     */
    data class Catalog(
        val type: String,
        val id: String,
        val order: Int,
        val customName: String?,
        val userHidden: Boolean
    )

    /**
     * One addon's sync-relevant settings. [customName] is the addon's own
     * display-name override — the sibling of [Catalog.customName], and just as
     * much a configuration.
     */
    data class Addon(
        val id: String,
        val enabled: Boolean,
        val catalogs: List<Catalog>,
        val customName: String? = null,
        /** Batch D2: URL rotation changes the signature so the account copy loses to it. */
        val manifestUrl: String = ""
    )

    /**
     * Stable fingerprint of the user-visible configuration. A write whose
     * fingerprint did not change is not an edit — which is how a manifest
     * refresh that only updates metadata (or a re-publish of an already
     * adopted blob) is prevented from claiming a newer timestamp.
     *
     * The ADDON list order is part of the fingerprint: the addons screen
     * renders the list in exactly this order and "move up/down" rewrites it,
     * and a rename is carried by [Addon.customName]. The order catalogs happen
     * to sit in inside one addon is NOT part of it, because a catalog carries
     * its global order explicitly ([Catalog.order]).
     *
     * That split is the point. Treating the addon list as unordered storage
     * meant a renamed or moved addon produced an unchanged fingerprint - no
     * fingerprint change, no edit stamp (see [shouldStampEdit]), so the next
     * pull from the account copy replaced the user's names and order and the
     * work had to be done again.
     */
    fun signature(addons: List<Addon>): String =
        addons.joinToString("\n") { addon ->
            val catalogs =
                addon.catalogs.sortedBy { it.order }.joinToString(",") { catalog ->
                    val type = catalog.type.lowercase()
                    "$type:${catalog.id}:${catalog.order}:" +
                        "${catalog.customName.orEmpty()}:${catalog.userHidden}"
                }
            "${addon.id}:${addon.manifestUrl}:${addon.enabled}:${addon.customName.orEmpty()}:$catalogs"
        }

    /**
     * True when a configuration write should claim a new edit timestamp.
     *
     * A change the USER made is an edit by definition, whatever it was
     * (renaming or moving a catalog, renaming or moving an addon, hiding a
     * catalog, enabling an addon), so it always stamps. [looksConfigured] is
     * only consulted for the rollout case - the first time a device is seen at
     * all - where the question is whether the configuration it is already
     * holding is deliberate or just the built-in defaults. That is what keeps
     * the guarantee "an untouched box can never out-stamp a configured one"
     * without also discarding a real edit the heuristics cannot see.
     */
    fun shouldStampEdit(
        previousSignature: String?,
        signature: String,
        userEdit: Boolean,
        configured: Boolean
    ): Boolean {
        if (previousSignature == signature) return false
        if (userEdit) return true
        return previousSignature == null && configured
    }

    /**
     * True when this device's configuration is deliberate: a catalog was
     * renamed, hidden from Home, or catalogs from different addons were
     * interleaved into a custom global order. A box that still holds only the
     * built-in defaults answers false and therefore publishes no edit stamp.
     *
     * Interleaving is the order signal: a default configuration keeps each
     * addon's catalogs in one contiguous run of the global order, so an addon
     * id appearing in two separate runs can only come from a user reorder.
     */
    fun looksConfigured(addons: List<Addon>): Boolean {
        if (addons.any { addon -> addon.customName != null }) return true

        if (addons.any { addon ->
                addon.catalogs.any { catalog ->
                    catalog.customName != null || catalog.userHidden
                }
            }
        ) {
            return true
        }

        val orderedAddonIds =
            addons.flatMap { addon -> addon.catalogs.map { addon.id to it.order } }
                .sortedBy { it.second }
                .map { it.first }
        if (orderedAddonIds.isEmpty()) return false

        var runs = 0
        var previous: String? = null
        orderedAddonIds.forEach { id ->
            if (id != previous) runs++
            previous = id
        }
        val addonsWithCatalogs =
            addons.filter { it.catalogs.isNotEmpty() }.map { it.id }.distinct().size
        return runs > addonsWithCatalogs
    }
}

/**
 * Publish/apply gate for the small opaque "things the user added to Home"
 * blobs: the imported collections list and the browse chips mirrored to Home.
 *
 * Both are FULL REPLACE on apply, so the account copy is whatever the last
 * writer pushed. That makes an empty local list dangerous — every device runs
 * the same periodic bulk push, so a TV that never imported a collection (or
 * mirrored a chip) would otherwise wipe the account's list for every other
 * device, which is exactly what "it doesn't sync" looks like from the
 * receiving end. A deliberate removal still propagates: it publishes through
 * the store's own save path, not through this gate.
 */
internal object HomeListBlobRules {

    /** Collections: publish only when this device actually has one imported. */
    fun shouldPublishCollections(urls: List<String>): Boolean = urls.isNotEmpty()

    /** Browse chips: publish only when this device actually has one mirrored. */
    fun shouldPublishBrowseShortcuts(shortcutsJson: String): Boolean =
        shortcutsJson.isNotBlank()

    /**
     * Built catalogs: publish only when this device actually has one built.
     *
     * Same full-replace reasoning as the chips above - and it matters more here,
     * because a catalog is a hand-composed rule set rather than one tap: one TV
     * that never opened the Catalog Builder must not erase the account's list.
     */
    fun shouldPublishCustomCatalogs(catalogsJson: String): Boolean =
        catalogsJson.isNotBlank()

    /**
     * Home order: publish only when this device has actually arranged a rail.
     *
     * Same reasoning as the other two full-replace blobs - the bulk push runs
     * on every device, so a TV that never touched its order would otherwise
     * publish an empty arrangement (stamped with its own push time) and erase
     * every sibling's rail order, which is what "the order never syncs" looks
     * like from the receiving end. A deliberate arrangement publishes through
     * [com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs.save], not through here.
     */
    fun shouldPublishHomeOrder(homeOrderJson: String): Boolean =
        homeOrderJson.isNotBlank()

    /**
     * The `updatedAt` a full-replace Home blob publishes. The content's OWN
     * last-change/adoption time wins; only a blob with no stamp at all
     * (written by a build that predates the stamp) falls back to [now], so it
     * still publishes once and self-heals on the next pull.
     *
     * This is the fix for "the order never syncs": these blobs used to publish
     * `updatedAt = now` on every bulk push, so any device that merely opened
     * the app re-stamped its unchanged copy with a fresh time and won the
     * last-write-wins race against a sibling's real edit. Publishing the
     * content's own change time means an untouched device republishes the same
     * old stamp and cannot revert a newer arrangement or chip list.
     */
    fun publishStamp(contentChangedAt: Long, now: Long): Long =
        if (contentChangedAt > 0L) contentChangedAt else now

    /**
     * Whether a pulled blob may replace local state: yes when it carries no
     * stamp (a build that predates the guard), otherwise only when it is not
     * older than the last local edit or adoption.
     */
    fun shouldApply(remoteUpdated: Long?, localSyncedAt: Long): Boolean =
        remoteUpdated == null || remoteUpdated >= localSyncedAt
}

/**
 * Publish/apply rules for the IPTV source config (`sync_prefs` key
 * "iptv_config").
 *
 * The reported failure: "the guest profile's IPTV didn't sync, every other
 * profile does". A guest profile is exactly the profile a second device has
 * nothing set up for — and the IPTV blob was the last full-replace blob still
 * publishing `updatedAt = now` from every bulk push, with no gate.
 *
 * Two things went wrong together, and neither is visible on the device that
 * configured the playlist:
 *  - the unconfigured device re-stamped its EMPTY config with a brand-new time
 *    on every sign-in / Sync now, so its empty blob won last-write-wins in the
 *    cloud and the configured sibling's real row was replaced by it — and it
 *    re-won it on each of that device's pushes, because its own stamp was
 *    always the newest,
 *  - the applier stamped `iptv_synced_at` even when it applied nothing (a blank
 *    playlist_url is skipped by design), so the empty blob also blocked the
 *    real config from landing on any device that pulled it.
 *
 * Hence: the published stamp is the config's OWN last change (never the
 * push's), a device with no edit of its own publishes nothing, and a pulled
 * config has to be strictly newer than this device's own last edit to apply.
 * A deliberate removal — clearing the playlist — IS an edit, so it still
 * propagates; what can no longer propagate is an untouched device's emptiness.
 */
internal object IptvConfigRules {

    /**
     * Whether this device has an IPTV source at all: a playlist, or an extra
     * one. Deliberately not the guide/EPG URL or the favorites — those are
     * refinements of a source, and a device that only ever typed an EPG URL
     * has no source to share.
     */
    fun looksConfigured(playlistUrl: String, extraPlaylistUrls: List<String>): Boolean =
        playlistUrl.isNotBlank() || extraPlaylistUrls.any { it.isNotBlank() }

    /**
     * Whether a config write should claim a new edit timestamp.
     *
     * [previousSignature] is the config this device last OBSERVED (the tracker
     * the applier refreshes on an adoption), and null means "first sight" - the
     * first build after the upgrade, where only a config that looks deliberate
     * may claim one. A later difference is a real change, because the only
     * other writer is the applier, which sets the tracker to what it adopted.
     */
    fun shouldStampEdit(
        previousSignature: String?,
        signature: String,
        configured: Boolean
    ): Boolean {
        if (previousSignature == signature) return false
        if (previousSignature != null) return true
        return configured
    }

    /**
     * The `updatedAt` an IPTV blob publishes: the config's own edit time, and 0
     * when this device has never changed its config. A never-edited device's
     * blob is never published anyway (see [shouldPublish]), and 0 loses every
     * last-write-wins comparison, so it could not blank a sibling's config even
     * if a future caller published it.
     */
    fun publishStamp(editedAt: Long): Long = editedAt

    /**
     * Publish only when this device's config out-runs the cloud copy it last
     * adopted. An untouched device has editedAt 0 and cloudEditedAt >= 0, so it
     * publishes nothing: an empty config can no longer travel.
     */
    fun shouldPublish(localEditedAt: Long, cloudEditedAt: Long): Boolean =
        localEditedAt > cloudEditedAt

    /** A remote config wins only when its edit is strictly newer than ours. */
    fun remoteConfigWins(remoteEditedAt: Long, localEditedAt: Long): Boolean =
        remoteEditedAt > localEditedAt

    /**
     * Whether a pulled blob may be adopted.
     *
     * A blob with no stamp at all comes from a build that predates the stamp and
     * is applied as it always was; otherwise the remote edit must be strictly
     * newer than this profile's own last edit here. Deliberately NOT compared
     * against `iptv_synced_at` the way it used to be: that key was stamped even
     * when the apply wrote nothing, so an empty blob from another device could
     * block the real config from ever landing (see this object's doc).
     */
    fun shouldApply(remoteUpdated: Long?, localEditedAt: Long): Boolean =
        remoteUpdated == null || remoteConfigWins(remoteUpdated, localEditedAt)

    /**
     * A3: the config fields a pulled blob carries.
     *
     * Null means the key was ABSENT - an older payload keeps the local value.
     * A present-but-blank scalar, or a present empty list, is a deliberate
     * REMOVAL and must be written as blank (the device that removed a source
     * or pressed CLEAR needs the other device to drop the credential URL and
     * stop refreshing it).
     */
    data class RemoteConfig(
        val playlistUrl: String?,
        val playlistName: String?,
        val epgUrl: String?,
        val extraPlaylistUrls: List<String>?,
        val extraEpgUrls: List<String>?
    )

    fun readConfig(payload: JsonObject): RemoteConfig {
        fun scalar(key: String): String? =
            if (!payload.containsKey(key)) null
            else (payload[key] as? JsonPrimitive)?.content.orEmpty()

        fun list(key: String): List<String>? =
            if (!payload.containsKey(key)) null
            else (payload[key] as? kotlinx.serialization.json.JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.content }
                .orEmpty()
                .filter { it.isNotBlank() }

        return RemoteConfig(
            playlistUrl = scalar("playlist_url"),
            playlistName = scalar("playlist_name"),
            epgUrl = scalar("epg_url"),
            extraPlaylistUrls = list("extra_playlist_urls"),
            extraEpgUrls = list("extra_epg_urls")
        )
    }
}

/**
 * Merge rules for the service-credential blob (`sync_prefs` key "api_keys"):
 * the TorBox, OpenSubtitles and MDBList keys.
 *
 * Each one is an account-level credential the viewer pastes ONCE, and each is
 * PER-KEY state, so the rules are the display-prefs ones lifted to credentials:
 * a key travels with the time it was last edited, a device only publishes keys
 * it has an opinion about, and a pulled key is adopted only when its edit is at
 * least as new as this device's own.
 *
 * Why per key rather than one blob stamp: a viewer pastes the TorBox key on one
 * TV and the MDBList key on the other, and a whole-blob last-write-wins would
 * lose one of them. Why an edit stamp at all: the blanks are the dangerous
 * part — a device that has never had a key pasted must not publish its empties
 * over the account's copy (the failure mode the Simkl session blob had), while
 * a deliberate CLEAR must still propagate, and only a stamp tells those two
 * apart.
 */
internal object ApiKeySyncRules {

    const val KEYS_FIELD = "keys"
    const val TIMESTAMPS_FIELD = "timestamps"

    /** The blob's own stamp: the newest local key edit, or 0 for "none". */
    fun latestStamp(stamps: Collection<Long>): Long = stamps.maxOrNull() ?: 0L

    /** Publish only when this device has an edit newer than the copy it adopted. */
    fun shouldPublish(latestLocalEditAt: Long, cloudEditedAt: Long): Boolean =
        latestLocalEditAt > cloudEditedAt

    /**
     * Whether a remote key may replace the local one. A device that never
     * touched the key accepts anything (stamp 0); otherwise the remote edit must
     * be at least as new, so two devices that paste the same key converge on one
     * instead of trading writes forever.
     */
    fun remoteKeyWins(remoteEditedAt: Long, localEditedAt: Long): Boolean =
        remoteEditedAt >= localEditedAt

    /**
     * Whether a key may travel in the blob at all (2026-12-12).
     *
     * It may not when it holds nothing. The field report: on the Dad profile -
     * ring unlocked, `secretBlobs enc=24`, sync clean - the OMDb, Anime Skip,
     * OpenSubtitles and Fanart keys read as missing while the account copy held
     * them. A BLANK is not an opinion about a credential, and both halves of the
     * blob used to treat it as one: [PrefsPayloadBuilder.buildApiKeys] published
     * a blank for any key that had an edit stamp (a key never pasted on this
     * device, or one whose local slot was empty for any reason), and
     * [PrefsPayloadBuilder]'s applier wrote that blank over the account's value
     * and stamped it, which then also blocked the good value from ever coming
     * back. An empty value therefore neither publishes nor applies; a key is
     * cleared on the device that clears it, and the sibling keeps its copy.
     */
    fun valueTravels(value: String): Boolean = value.isNotBlank()
}

/**
 * Publish/apply rules for the manual "Mark as Watched" override set
 * (`watched_overrides` prefs file, key "watched_overrides").
 *
 * The failure this closes: a device that has never hand-marked a title — or
 * whose overrides a repair cleared — published its EMPTY override set from the
 * bulk push on every sign-in / Sync now, stamped with its own push time. The
 * pull/realtime apply on every sibling then replaced their hand-marked set
 * with that blank, about a second later, and with no cloud row of its own to
 * disagree with (the cloud's watched rows are per title) there was nothing
 * left to correct it: server-derived state stayed right while every MANUAL
 * mark vanished, on every device.
 *
 * So the blob gets the two rules the other full-replace blobs already have,
 * plus the one only this blob needs because its emptiness is legal:
 *
 *  - the bulk push never publishes an empty set. An unmark is an edit, and
 *    edits publish through the store's own save path
 *    ([com.kennyb1201.kbstream.data.watched.WatchedStatusRepository]);
 *  - an apply has to be at least as new as this device's own last override
 *    edit or adoption, so an older copy cannot revert a newer local mark;
 *  - an EMPTY payload is adopted only when it says it means it
 *    ([CLEARED_FIELD], which [PrefsPayloadBuilder.buildWatchedOverrides] sets
 *    on every payload). A blank blob published by a build that predates the
 *    publish gate carries no such field and is ignored — otherwise the poison
 *    would still have to be applied once to be repaired.
 *
 * The set is also PER KEY now, for the other half of the same story: a single
 * whole-set stamp made the blob last-writer-wins, so a title hand-marked on one
 * TV was erased by the other TV's later mark of a DIFFERENT title (each device
 * published its own set, and the newer one replaced it outright). Every key
 * travels with its own edit time ([TIMESTAMPS_FIELD]), an unmark travels as an
 * edit of its own ([REMOVED_FIELD], the only thing that stops an older mark on
 * another device from putting the title back), and the apply is a per-key merge
 * ([merge]) instead of a replacement. The whole-set stamp and the two gates
 * above stay as the coarse "is this copy newer than what I know" guard.
 */
internal object WatchedOverridesRules {

    /** The prefs file (before profile scoping) and the set inside it. */
    const val STORE = "kbstream_watched_overrides"
    const val SET_KEY = "watched_overrides"

    /** This device's own last override edit, and the last blob it adopted. */
    const val EDITED_AT_KEY = "watched_overrides_edited_at"
    const val SYNCED_AT_KEY = "watched_overrides_synced_at"

    /** True in a payload that MEANS to carry an empty set. */
    const val CLEARED_FIELD = "cleared"

    // ── Per-key state ───────────────────────────────────────────────
    // The set used to travel as ONE set with ONE stamp, so whichever blob was
    // newer replaced the whole thing: a title hand-marked on one TV was erased
    // by the other TV's later mark of a DIFFERENT title. Each key therefore
    // carries its own edit time, exactly like the display prefs and the service
    // credentials, and the merge is per key.

    /** key -> when this device last marked it (the key is in the set). */
    const val KEY_STAMPS_KEY = "watched_overrides_key_stamps"

    /**
     * key -> when this device last UNMARKED it (the key is out of the set).
     *
     * An unmark is an edit like any other, and this is the only record that
     * keeps the title the viewer just unmarked from being put back by a
     * sibling's older mark.
     */
    const val REMOVED_KEY = "watched_overrides_removed"

    /** Payload fields: the per-key mark stamps, and the unmarks. */
    const val TIMESTAMPS_FIELD = "timestamps"
    const val REMOVED_FIELD = "removed"

    /**
     * The bulk push never publishes an EMPTY override set (see pushPrefsBlobs).
     * [removed] is the unmarks: a device that only ever unmarked still has
     * something to say, so the gate is "nothing at all to report", not
     * "no marks".
     */
    fun shouldPublish(overrides: Set<String>, removed: Set<String> = emptySet()): Boolean =
        overrides.isNotEmpty() || removed.isNotEmpty()

    /** What a pulled blob does to this device's set. */
    data class Merge(
        /** Keys to add to the local set. */
        val added: Set<String>,
        /** Keys to take out of the local set. */
        val removed: Set<String>,
        /** The per-key edit stamps this device adopts with them. */
        val stamps: Map<String, Long>
    ) {
        val isEmpty: Boolean
            get() = added.isEmpty() && removed.isEmpty() && stamps.isEmpty()
    }

    /**
     * This device's opinion per key: the newer of a mark and an unmark.
     *
     * The merge compares against one stamp per key, so a key that is present
     * must not hide an unmark of the same key that came later.
     */
    fun opinions(marks: Map<String, Long>, removed: Map<String, Long>): Map<String, Long> {
        val out = LinkedHashMap(removed)
        marks.forEach { (key, at) -> out[key] = maxOf(out[key] ?: 0L, at) }
        return out
    }

    /**
     * Per-key merge of a pulled blob.
     *
     * [localStamps] must carry every key this device has an opinion about - a
     * mark OR an unmark (see [opinions]) - because the unmark is the only thing
     * that stops a sibling's older mark from putting the title back. A key
     * neither side names is left alone, and a remote opinion is adopted when
     * its stamp is at least as new as this device's own: ties go to the sender,
     * so two devices that mark the same title converge on one stamp instead of
     * trading writes forever.
     */
    fun merge(
        incoming: Set<String>,
        incomingStamps: Map<String, Long>,
        incomingRemoved: Map<String, Long>,
        localKeys: Set<String>,
        localStamps: Map<String, Long>
    ): Merge {
        // One opinion per key, the way the wire has one: a key is either marked
        // with a stamp or unmarked with one. A payload that somehow names both
        // is resolved by the later stamp rather than applied twice.
        val opinions = LinkedHashMap<String, Pair<Boolean, Long>>()
        (incoming + incomingStamps.keys).forEach { key ->
            opinions[key] = true to (incomingStamps[key] ?: 0L)
        }
        incomingRemoved.forEach { (key, stamp) ->
            val marked = opinions[key]
            if (marked == null || stamp >= marked.second) opinions[key] = false to stamp
        }

        val added = mutableSetOf<String>()
        val removed = mutableSetOf<String>()
        val stamps = mutableMapOf<String, Long>()
        opinions.forEach { (key, opinion) ->
            if (key.isBlank()) return@forEach
            val (marked, stamp) = opinion
            if (stamp < (localStamps[key] ?: 0L)) return@forEach
            stamps[key] = stamp
            if (marked) {
                added += key
            } else if (key in localKeys) {
                removed += key
            }
        }
        return Merge(added, removed, stamps)
    }

    /** The per-key stamps as one JSON object string (the stored form). */
    fun encodeStamps(stamps: Map<String, Long>): String =
        JsonObject(stamps.mapValues { (_, at) -> JsonPrimitive(at) }).toString()

    /** Reads [encodeStamps] back; anything unreadable reads as "no opinion". */
    fun decodeStamps(raw: String?): Map<String, Long> {
        if (raw.isNullOrBlank()) return emptyMap()
        val obj = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull()
            ?: return emptyMap()
        return obj
            .mapNotNull { (key, value) ->
                (value as? JsonPrimitive)?.content?.toLongOrNull()?.let { at -> key to at }
            }
            .toMap()
    }

    /**
     * Whether a pulled blob may replace the local set. [localSyncedAt] is the
     * newer of this device's last override edit and the last blob it adopted.
     */
    fun shouldApply(
        remoteUpdated: Long?,
        localSyncedAt: Long,
        incoming: Set<String>,
        deliberateClear: Boolean
    ): Boolean {
        if (incoming.isEmpty() && !deliberateClear) return false
        return remoteUpdated == null || remoteUpdated >= localSyncedAt
    }
}

/**
 * The hidden-titles merge's decisions, in one place (see
 * `HiddenTitles.mergeFromSync`).
 *
 * The set is merged per TITLE and never replaced wholesale, so the only
 * conflict it can have is a hide against an unhide of the SAME title. That is
 * why there is one precedence rule here and no blob stamp: a stamp would bring
 * back exactly the whole-set race the per-title timestamps remove.
 */
internal object HiddenTitlesRules {

    /**
     * How many removal records a device keeps, newest first.
     *
     * `LibraryTombstones.MAX_ENTRIES`, for the same reason: a record that grows
     * per removal must not grow without end. Pruning can in principle let a
     * device that has been offline for a very long time re-propagate a stale
     * hide - the limitation the library record already accepts.
     */
    const val MAX_REMOVED = 2_000

    /**
     * The live entries' own ceiling (m27), the other half of the same spec.
     *
     * Removal records were capped from the start; the entries set was not, and
     * `encodedForSync` ships it whole - so the hidden_titles payload could grow
     * without bound and every bulk push/pull carried all of it. Enforced at
     * HiddenTitles.write, oldest-first, exactly as [MAX_REMOVED] is.
     */
    const val MAX_ENTRIES = 2_000

    /**
     * True when a removal record wins over a hide.
     *
     * A tie goes to the UNHIDE: hide-then-unhide inside one millisecond must not
     * resurrect the title on a sibling, and "the viewer took it back" is the
     * intent a tie is most likely to carry.
     */
    fun tombstoneWins(hideAt: Long, tombstoneAt: Long): Boolean = tombstoneAt >= hideAt

    /** True when a hide is newer than its removal record, which is then pruned. */
    fun hideSupersedesTombstone(hideAt: Long, tombstoneAt: Long): Boolean = hideAt > tombstoneAt

    /**
     * The bulk push never publishes an empty set - but "empty" is hides AND
     * removals, the watched-overrides gate rather than the taste one: a device
     * whose only edit was an unhide still has something to say, and gating on
     * hides alone would strand it (and let a fresh device blank the account's
     * set before its first pull).
     */
    fun shouldPublish(hides: Int, removals: Int): Boolean = hides > 0 || removals > 0
}
