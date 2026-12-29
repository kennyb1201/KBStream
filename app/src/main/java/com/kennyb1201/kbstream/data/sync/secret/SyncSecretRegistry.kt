package com.kennyb1201.kbstream.data.sync.secret

import com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder
import com.kennyb1201.kbstream.data.sync.SyncKeys

/**
 * Which `sync_prefs` keys carry a credential, and which do not (release
 * blocker spec 2026-12-11, F1).
 *
 * RLS stops another USER from reading a row. It does nothing against the
 * operator side: whoever holds the service-role key - Kenny, a support console,
 * or whoever ends up with a Supabase backup - reads every row as written. The
 * rows this list marks [SECRET] therefore leave the device as a
 * [SyncSecretEnvelope] ciphertext and are never stored in the clear again.
 *
 * ## Why a registry and not a per-builder decision
 *
 * The classification has to hold for keys nobody has written yet. A new blob
 * whose author forgets to ask is exactly how a refresh token ends up plaintext
 * for a release, so the completeness of this list is enforced by a test
 * ([com.kennyb1201.kbstream.data.sync.secret.SyncSecretRegistryContractTest])
 * that reads [PrefsPayloadBuilder]'s source for every `const val KEY_` and
 * fails when one is in neither set. Adding a pref key without classifying it
 * is a red build, not a review comment.
 *
 * ## What is SECRET, and why each one
 *
 *  - the six tracker sessions: an access/refresh token is the grant itself;
 *  - `api_keys`: TorBox / MDBList / OMDb / OpenSubtitles keys, all billable;
 *  - `iptv_config`: provider URLs that embed a username and password;
 *  - `addons`: a manifest URL can embed a private config (and often does);
 *  - `profiles`: PIN hashes. A hash of a 4-digit PIN is a 4-digit PIN.
 *
 * Everything else is viewer state: settings, rails, order, lists, history
 * pointers, watch stamps. It is personal, it is covered by RLS, and encrypting
 * it would only cost the operator-side support that this data exists for.
 * [PLAIN] is a decision too, and it is written down here rather than implied.
 */
internal object SyncSecretRegistry {

    /** Keys whose payload must never be readable in the cloud. */
    val secretKeys: Set<String> = setOf(
        PrefsPayloadBuilder.KEY_SIMKL_AUTH,
        PrefsPayloadBuilder.KEY_TRAKT_AUTH,
        PrefsPayloadBuilder.KEY_BINGECAT_AUTH,
        PrefsPayloadBuilder.KEY_KITSU_AUTH,
        PrefsPayloadBuilder.KEY_MAL_AUTH,
        PrefsPayloadBuilder.KEY_ANILIST_AUTH,
        PrefsPayloadBuilder.KEY_API_KEYS,
        PrefsPayloadBuilder.KEY_IPTV,
        PrefsPayloadBuilder.KEY_ADDONS,
        PrefsPayloadBuilder.KEY_PROFILES
    )

    /**
     * Keys that stay plaintext on purpose: viewer state whose only protection
     * is RLS, stated here so the choice is auditable.
     */
    val plainKeys: Set<String> = setOf(
        PrefsPayloadBuilder.KEY_DISPLAY_PREFS,
        PrefsPayloadBuilder.KEY_LIBRARY_HOME_RAILS,
        PrefsPayloadBuilder.KEY_SIMKL_LINK,
        PrefsPayloadBuilder.KEY_BINGECAT_PROFILE_MAP,
        PrefsPayloadBuilder.KEY_WATCHED_OVERRIDES,
        PrefsPayloadBuilder.KEY_HOME_ORDER,
        PrefsPayloadBuilder.KEY_BROWSE_SHORTCUTS,
        PrefsPayloadBuilder.KEY_CUSTOM_CATALOGS,
        PrefsPayloadBuilder.KEY_COLLECTIONS,
        PrefsPayloadBuilder.KEY_BADGE_PACK,
        PrefsPayloadBuilder.KEY_LIBRARY,
        PrefsPayloadBuilder.KEY_LIBRARY_LISTS,
        PrefsPayloadBuilder.KEY_DISMISSALS,
        PrefsPayloadBuilder.KEY_STATUS_SUPPRESSION,
        PrefsPayloadBuilder.KEY_TASTE_SIGNALS,
        PrefsPayloadBuilder.KEY_HIDDEN_TITLES,
        PrefsPayloadBuilder.KEY_PICKER_NOT_TONIGHT,
        PrefsPayloadBuilder.KEY_AIR_REMINDERS
    )

    val allKeys: Set<String> = secretKeys + plainKeys

    /**
     * True when [storedOrBareKey] is a SECRET blob.
     *
     * Accepts both shapes because the two call sites differ: the writer holds
     * the bare key ("trakt_auth"), the reader holds the stored one
     * ("p:<profileId>:trakt_auth"). [SyncKeys.unscoped] is the same stripper the
     * pull already uses, so a profile-scoped key cannot sneak past the check by
     * being read in the other shape.
     */
    fun isSecret(storedOrBareKey: String): Boolean =
        SyncKeys.unscoped(storedOrBareKey) in secretKeys

    /** True for a key this registry does not know - a bug, not a policy. */
    fun isUnclassified(storedOrBareKey: String): Boolean =
        SyncKeys.unscoped(storedOrBareKey) !in allKeys
}
