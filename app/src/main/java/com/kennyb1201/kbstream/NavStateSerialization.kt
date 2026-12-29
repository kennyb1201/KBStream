package com.kennyb1201.kbstream

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import com.kennyb1201.kbstream.data.tmdb.TmdbCastMember
import com.kennyb1201.kbstream.ui.detail.StreamsTarget
import org.json.JSONArray
import org.json.JSONObject

// ---------------------------------------------------------------------------
// Screen persistence (rememberSaveable).
//
// The Screen sealed class is not directly saveable, so it is encoded to/from
// JSON. Only the navigation-essential fields are kept; returnTo chains are
// capped at MAX_RETURN_DEPTH and anything unparseable restores Home, so a
// restored screen always has a valid back destination and can never crash the
// app on restore. The Player screen runs in its own activity and is mapped to
// the screen underneath it (never relaunch a dead playback URL).
//
// Lives outside MainActivity.kt only to keep that file readable; MainActivity
// wires the saver into rememberSaveable and uses the helpers below.
// ---------------------------------------------------------------------------

internal const val SCREEN_TYPE_KEY = "type"
internal const val MAX_RETURN_DEPTH = 2

internal object ScreenSaver : Saver<Screen, String> {
    override fun SaverScope.save(value: Screen): String =
        encodeScreenJson(value)

    override fun restore(value: String): Screen? =
        decodeScreen(
            runCatching { JSONObject(value) }.getOrNull()
        )
}

/**
 * A Screen as the JSON text [ScreenSaver] stores.
 *
 * Shared by both savers below, because `save` is a member OF the [Saver]
 * interface (it is declared on [SaverScope]) and so cannot be delegated across
 * two saver instances — the encoding itself is the part that can be.
 */
private fun encodeScreenJson(value: Screen): String =
    encodeScreen(
        // The Player screen runs in its own activity: persist what is under it
        // rather than a dead playback URL that could never be relaunched.
        if (value is Screen.Player) value.returnTo else value
    ).toString()

/**
 * The screen a launch opens on.
 *
 * Who's Watching is the entry screen whenever the device holds profiles AND
 * the viewer has left the launch picker on ([showProfilePicker], the default),
 * so every session starts under a chosen identity. Turning the row off skips
 * the picker: `ProfileManager.init` has already re-established the last used
 * profile before the first composition, so the launch goes straight to Home as
 * that profile. Only a profile-less install — a fresh one, or one whose
 * profiles were all deleted — falls through to Home either way, where first-run
 * onboarding lives.
 *
 * A named function rather than a read inline at the state, because both halves
 * of the gate have to agree: the value the state starts on ([launchScreenSaver]'s
 * entry screen) and the value a restore is allowed to hand back.
 */
internal fun launchScreen(
    profilesExist: Boolean,
    showProfilePicker: Boolean = true
): Screen =
    if (profilesExist && showProfilePicker) Screen.ProfilePicker() else Screen.Home

/**
 * Whether this activity create is a LAUNCH or a return.
 *
 * A launch is the one case the picker gates: with profiles on the device it
 * deliberately discards whatever was saved and opens on Who's Watching. A
 * rebuild is not a launch - a configuration change re-creates the activity in
 * the same process, and handing back the picker threw the viewer out of
 * whatever they were doing every time the phone turned.
 *
 * [hasSavedState] is the third case, and it is the phone's: Android kills a
 * backgrounded process routinely, so switching to another app and coming back
 * is a NEW process carrying the kept task's state. The viewer never left, an
 * active profile is already re-established by `ProfileManager.init`, and the
 * saved screen is the one they were on - so that create is a return, not a
 * launch, or every app switch reopens Who's Watching. [shellStarted] cannot
 * tell those apart (it is process-scoped, and the process is new), which is
 * why the saved state is the evidence.
 *
 * A television keeps the older rule exactly: `coldLaunch` is only relaxed on a
 * phone, because "each session starts under a chosen identity" is the
 * designed TV behaviour and its gate must stay byte-identical.
 */
internal fun isColdLaunch(
    shellStarted: Boolean,
    isTv: Boolean,
    hasSavedState: Boolean
): Boolean = !shellStarted && (isTv || !hasSavedState)

/**
 * [ScreenSaver] with the launch gate folded into the restore path.
 *
 * The picker used to be forced by a `LaunchedEffect(Unit)` sitting beside the
 * screen state, and an effect runs a frame AFTER the first composition: a
 * launch with profiles on the device therefore painted Home — its rail loaders
 * and their placeholder posters included — underneath Who's Watching for a
 * frame before the picker replaced it. Deciding it here removes that frame, so
 * the first composition already IS the picker and Home never composes at all.
 *
 * On a COLD launch with profiles on the device no restored screen is honoured,
 * not even the Detail/Streams screen [ScreenSaver] exists to keep, because the
 * effect this replaces overrode every one of them the same way. Without profiles
 * this is [ScreenSaver] itself, so the restore behaves exactly as it always
 * did.
 *
 * [coldLaunch] is the half that keeps a phone rotation out of the picker. A
 * configuration change re-creates MainActivity in the SAME process, and the
 * rebuilt instance restores this state — but that restore is not a launch, so
 * handing back Who's Watching threw the viewer out of whatever they were doing
 * every time the device turned. Only the process's first activity create is
 * gated; a rebuild keeps the screen it saved.
 *
 * That last sentence used to end "process death still starts a new process, so
 * a restored app still opens on the picker" - which is the right TV rule and
 * the wrong phone one. On a phone the process dies from an app switch, and the
 * viewer did not leave: [isColdLaunch] decides which creates are launches, and
 * only those reach the picker branch below.
 */
internal fun launchScreenSaver(
    profilesExist: Boolean,
    coldLaunch: Boolean = true,
    showProfilePicker: Boolean = true
): Saver<Screen, String> =
    if (!profilesExist || !coldLaunch || !showProfilePicker) {
        ScreenSaver
    } else {
        Saver(
            save = { encodeScreenJson(it) },
            restore = { Screen.ProfilePicker() }
        )
    }

internal fun encodeScreen(
    screen: Screen,
    depth: Int = 0
): JSONObject = JSONObject().apply {
    put(SCREEN_TYPE_KEY, screen.typeName())

    when (screen) {
        is Screen.Addons -> {
            if (depth < MAX_RETURN_DEPTH) {
                put("returnTo", encodeScreen(screen.returnTo, depth + 1))
            }
        }
        is Screen.CatalogBuilder -> {
            if (depth < MAX_RETURN_DEPTH) {
                put("returnTo", encodeScreen(screen.returnTo, depth + 1))
            }
        }
        // Simkl carries a returnTo like Add-ons (Settings vs onboarding's
        // Home): a restore that forgot it dropped the header button's
        // destination back to the default.
        is Screen.History -> {
            if (depth < MAX_RETURN_DEPTH) {
                put("returnTo", encodeScreen(screen.returnTo, depth + 1))
            }
        }
        // Simkl carries a returnTo like Add-ons (Settings vs onboarding's
        // Home): a restore that forgot it dropped the header button's
        // destination back to the default.
        is Screen.Simkl -> {
            if (depth < MAX_RETURN_DEPTH) {
                put("returnTo", encodeScreen(screen.returnTo, depth + 1))
            }
        }
        // Trakt's connect page carries its own return destination too, for the
        // same reason Simkl's does: it is opened from a tracker row whose Back
        // must land back on that row.
        is Screen.Trakt -> {
            if (depth < MAX_RETURN_DEPTH) {
                put("returnTo", encodeScreen(screen.returnTo, depth + 1))
            }
        }
        // BingeCat's connect page carries its own return destination for the
        // same reason: it is opened from a settings row whose Back must land
        // back on that row.
        is Screen.BingeCat -> {
            if (depth < MAX_RETURN_DEPTH) {
                put("returnTo", encodeScreen(screen.returnTo, depth + 1))
            }
        }
        is Screen.YearReview -> {
            screen.year?.let { put("year", it) }
            if (depth < MAX_RETURN_DEPTH) {
                put("returnTo", encodeScreen(screen.returnTo, depth + 1))
            }
        }
        // The public-lists browser carries its vendor as well as its return
        // destination: both are part of what the screen was.
        is Screen.PublicLists -> {
            put("vendor", screen.vendor)
            if (depth < MAX_RETURN_DEPTH) {
                put("returnTo", encodeScreen(screen.returnTo, depth + 1))
            }
        }
        is Screen.Guide -> {
            if (depth < MAX_RETURN_DEPTH && screen.returnTo != Screen.Home) {
                put("returnTo", encodeScreen(screen.returnTo, depth + 1))
            }
        }
        is Screen.Detail -> {
            // The MEDIA type, under its own key (spec 2026-11-30, production-chip
            // Back, F0). This used to be written as "type" - the very key the
            // codec uses for the SCREEN KIND (`SCREEN_TYPE_KEY`) - so this line
            // overwrote the `"type": "detail"` written above with
            // "movie"/"tv", and `decodeScreen` could never match its own
            // "detail" arm: every encoded Detail decoded to Home. That is what
            // made Back from a studio / actor / tag page land on Home (their
            // returnTo is this Detail), and it silently broke a Detail's own
            // restore as well.
            put("mediaType", screen.type)
            put("id", screen.id)
            // pendingTarget is deliberately NOT persisted: it is a one-shot
            // "play this now" instruction, and restoring it made a recreated
            // app silently auto-play that episode again - which reads as the
            // binge restarting from the episode it began on. The Detail page
            // still opens; the user presses play. (decodeScreen still accepts
            // the key, so an older saved bundle stays loadable.)
            screen.itemPoster?.let { put("itemPoster", it) }
            screen.itemBackdrop?.let { put("itemBackdrop", it) }
            screen.itemClearLogo?.let { put("itemClearLogo", it) }
            screen.itemOverview?.let { put("itemOverview", it) }
            if (depth < MAX_RETURN_DEPTH) {
                put("returnTo", encodeScreen(screen.returnTo, depth + 1))
            }
        }
        is Screen.Actor -> {
            put("personId", screen.personId)
            if (screen.entryRole != com.kennyb1201.kbstream.ui.actor.ActorEntryRole.CAST) {
                put("entryRole", screen.entryRole.name)
            }
            screen.entryCreditKey?.takeIf { it.isNotBlank() }?.let { put("entryCreditKey", it) }
            if (depth < MAX_RETURN_DEPTH) {
                put("returnTo", encodeScreen(screen.returnTo, depth + 1))
            }
        }
        is Screen.Studio -> {
            put("id", screen.id)
            put("name", screen.name)
            put("isNetwork", screen.isNetwork)
            screen.providerId?.let { put("providerId", it) }
            screen.networkOrCompanyId?.let { put("networkOrCompanyId", it) }
            if (screen.networkIsCompany) put("networkIsCompany", true)
            screen.originalsCompanyId?.let { put("originalsCompanyId", it) }
            if (depth < MAX_RETURN_DEPTH) {
                put("returnTo", encodeScreen(screen.returnTo, depth + 1))
            }
        }
        is Screen.Decade -> {
            put("decadeStart", screen.decadeStart)
            put("name", screen.name)
            if (depth < MAX_RETURN_DEPTH) {
                put("returnTo", encodeScreen(screen.returnTo, depth + 1))
            }
        }
        is Screen.Tag -> {
            put("id", screen.id)
            put("name", screen.name)
            put("isKeyword", screen.isKeyword)
            // No mediaType: the tag page lists both media types and no longer
            // distinguishes them (audit 2026-11-30, B4). Older saved state that
            // still carries the key is ignored by the decode below.
            if (depth < MAX_RETURN_DEPTH) {
                put("returnTo", encodeScreen(screen.returnTo, depth + 1))
            }
        }
        is Screen.Collection -> {
            put("id", screen.id)
            put("name", screen.name)
            if (depth < MAX_RETURN_DEPTH) {
                put("returnTo", encodeScreen(screen.returnTo, depth + 1))
            }
        }
        is Screen.CatalogGrid -> {
            put("title", screen.title)
            put("addonName", screen.addonName)
            // The rail's identity, when the route carries one: absent keys
            // decode back to null, which is the name-pair lookup an older
            // saved state (or a nameless catalog) needs.
            screen.catalogId?.let { put("catalogId", it) }
            // Same collision as Detail's: a rail's media type must not
            // overwrite the screen kind (spec 2026-11-30, production-chip
            // Back).
            screen.type?.let { put("mediaType", it) }
            // A pinned Library list's route identity, so a restore reopens the
            // same list through the pinned loader rather than the catalog arm.
            screen.pinSource?.let { put("pinSource", it) }
            screen.pinId?.let { put("pinId", it) }
            if (depth < MAX_RETURN_DEPTH) {
                put("returnTo", encodeScreen(screen.returnTo, depth + 1))
            }
        }
        is Screen.ProfilePicker -> {
            // returnTo is nullable (entry picker has none) — only encode a
            // real destination so decode can distinguish "absent" from Home.
            screen.returnTo?.let { target ->
                if (depth < MAX_RETURN_DEPTH) {
                    put("returnTo", encodeScreen(target, depth + 1))
                }
            }
        }
        is Screen.ProfileEdit -> {
            screen.editingProfileId?.let { put("editingProfileId", it) }
            // returnTo is nullable (picker path has none) — only encode a
            // real destination so decode can distinguish "absent" from Home.
            screen.returnTo?.let { target ->
                if (depth < MAX_RETURN_DEPTH) {
                    put("returnTo", encodeScreen(target, depth + 1))
                }
            }
        }
        is Screen.KBFolder -> {
            put("folderId", screen.folderId)
            if (depth < MAX_RETURN_DEPTH) {
                put("returnTo", encodeScreen(screen.returnTo, depth + 1))
            }
        }
        is Screen.Streams -> {
            put("target", encodeTarget(screen.target))
            put("parentId", screen.parentId)
            put("parentType", screen.parentType)
            screen.itemPoster?.let { put("itemPoster", it) }
            screen.backdropUrl?.let { put("backdropUrl", it) }
            screen.clearLogoUrl?.let { put("clearLogoUrl", it) }
            screen.overview?.let { put("overview", it) }
            put("cast", JSONArray().apply {
                screen.cast.forEach { member ->
                    put(
                        JSONObject().apply {
                            put("id", member.id)
                            put("name", member.name)
                            member.character?.let { put("character", it) }
                            member.profilePath?.let { put("profilePath", it) }
                        }
                    )
                }
            })
            if (depth < MAX_RETURN_DEPTH) {
                put("returnTo", encodeScreen(screen.returnTo, depth + 1))
            }
        }
        is Screen.Player -> Unit // mapped to returnTo by the saver; never encoded directly
        else -> Unit // plain objects carry no payload
    }
}

internal fun decodeScreen(
    json: JSONObject?,
    depth: Int = 0
): Screen {
    if (json == null || depth > MAX_RETURN_DEPTH) return Screen.Home
    return try {
        when (json.optString(SCREEN_TYPE_KEY)) {
            "home" -> Screen.Home
            "addons" -> Screen.Addons(
                returnTo = decodeScreen(json.optJSONObject("returnTo"), depth + 1)
            )
            "catalogBuilder" -> Screen.CatalogBuilder(
                returnTo = decodeScreen(json.optJSONObject("returnTo"), depth + 1)
            )
            "search" -> Screen.Search
            "simkl" -> Screen.Simkl(
                returnTo = decodeScreen(json.optJSONObject("returnTo"), depth + 1)
            )
            "trakt" -> Screen.Trakt(
                returnTo = decodeScreen(json.optJSONObject("returnTo"), depth + 1)
            )
            "bingecat" -> Screen.BingeCat(
                returnTo = decodeScreen(json.optJSONObject("returnTo"), depth + 1)
            )
            // The public-lists browser: the vendor is part of the route, so a
            // restore reopens the surface the viewer was in. An unknown vendor
            // string decodes to the default, which the screen then normalises.
            "publicLists" -> Screen.PublicLists(
                vendor = json.optString("vendor", "trakt"),
                returnTo = decodeScreen(json.optJSONObject("returnTo"), depth + 1)
            )
            "guide" -> Screen.Guide(
                returnTo = json.optJSONObject("returnTo")?.let {
                    decodeScreen(it, depth + 1)
                } ?: Screen.Home
            )
            // The hub always restores as the plain hub. The detail ids a
            // Screen.Sports may carry are a one-shot "reopen the sheet this game
            // was played from" and are deliberately NOT persisted: a restored
            // hub was not returned to by a player, so it must not raise a sheet
            // the viewer never opened.
            "sports" -> Screen.Sports()
            "library" -> Screen.Library
            "settings" -> Screen.Settings
            // The phone's remote is a live connection, not a place: restoring it
            // without a socket would draw a keyboard with nothing on the other
            // end, so a restored route starts discovery from scratch.
            "remote" -> Screen.Remote
            "stats" -> Screen.Stats
            "history" -> Screen.History(
                returnTo = decodeScreen(json.optJSONObject("returnTo"), depth + 1)
            )
            // The year's own numbers are cached per (profile, year) and are
            // cheap to rebuild, so only the route is restored - the year the
            // viewer was looking at is part of what the screen was.
            "yearReview" -> Screen.YearReview(
                year = json.optNullableInt("year"),
                returnTo = decodeScreen(json.optJSONObject("returnTo"), depth + 1)
            )
            "detail" -> Screen.Detail(
                type = json.optString("mediaType", "movie"),
                id = json.optString("id"),
                pendingTarget = json.optJSONObject("pendingTarget")
                    ?.let { decodeTarget(it) },
                itemPoster = json.optNullableString("itemPoster"),
                returnTo = decodeScreen(json.optJSONObject("returnTo"), depth + 1),
                itemBackdrop = json.optNullableString("itemBackdrop"),
                itemClearLogo = json.optNullableString("itemClearLogo"),
                itemOverview = json.optNullableString("itemOverview")
            )
            "actor" -> Screen.Actor(
                personId = json.optInt("personId"),
                returnTo = decodeScreen(json.optJSONObject("returnTo"), depth + 1),
                entryRole = com.kennyb1201.kbstream.ui.actor.ActorEntryRole.entries
                    .firstOrNull { it.name == json.optNullableString("entryRole") }
                    ?: com.kennyb1201.kbstream.ui.actor.ActorEntryRole.CAST,
                entryCreditKey = json.optNullableString("entryCreditKey")
            )
            "studio" -> Screen.Studio(
                id = json.optInt("id"),
                name = json.optString("name"),
                isNetwork = json.optBoolean("isNetwork"),
                providerId = json.optInt("providerId").takeIf { it != 0 },
                networkOrCompanyId = json.optInt("networkOrCompanyId").takeIf { it != 0 },
                networkIsCompany = json.optBoolean("networkIsCompany"),
                originalsCompanyId = json.optInt("originalsCompanyId").takeIf { it != 0 },
                returnTo = decodeScreen(json.optJSONObject("returnTo"), depth + 1)
            )
            "decade" -> Screen.Decade(
                decadeStart = json.optInt("decadeStart"),
                name = json.optString("name"),
                returnTo = decodeScreen(json.optJSONObject("returnTo"), depth + 1)
            )
            "tag" -> Screen.Tag(
                id = json.optInt("id"),
                name = json.optString("name"),
                isKeyword = json.optBoolean("isKeyword"),
                returnTo = decodeScreen(json.optJSONObject("returnTo"), depth + 1)
            )
            "collection" -> Screen.Collection(
                id = json.optInt("id"),
                name = json.optString("name"),
                returnTo = decodeScreen(json.optJSONObject("returnTo"), depth + 1)
            )
            "catalogGrid" -> Screen.CatalogGrid(
                title = json.optString("title"),
                addonName = json.optString("addonName"),
                catalogId = json.optNullableString("catalogId"),
                type = json.optNullableString("mediaType"),
                pinSource = json.optNullableString("pinSource"),
                pinId = json.optNullableString("pinId"),
                returnTo = decodeScreen(json.optJSONObject("returnTo"), depth + 1)
            )
            "profilePicker" -> Screen.ProfilePicker(
                returnTo = json.optJSONObject("returnTo")
                    ?.let { decodeScreen(it, depth + 1) }
            )
            "profileEdit" -> Screen.ProfileEdit(
                editingProfileId = json.optNullableString("editingProfileId"),
                // Absent key -> null (picker path); decodeScreen(null) would
                // wrongly default to Home.
                returnTo = json.optJSONObject("returnTo")
                    ?.let { decodeScreen(it, depth + 1) }
            )
            "kbFolder" -> Screen.KBFolder(
                folderId = json.optString("folderId"),
                returnTo = decodeScreen(json.optJSONObject("returnTo"), depth + 1)
            )
            // Legacy saved state from when the manager was its own screen:
            // no returnTo was ever recorded, so Back goes Home.
            "kbManager" -> Screen.Addons()
            "streams" -> {
                val target = json.optJSONObject("target")
                    ?.let { decodeTarget(it) }
                    ?: return Screen.Home
                Screen.Streams(
                    target = target,
                    parentId = json.optString("parentId"),
                    returnTo = decodeScreen(json.optJSONObject("returnTo"), depth + 1),
                    parentType = json.optString("parentType", "movie"),
                    itemPoster = json.optNullableString("itemPoster"),
                    backdropUrl = json.optNullableString("backdropUrl"),
                    clearLogoUrl = json.optNullableString("clearLogoUrl"),
                    overview = json.optNullableString("overview"),
                    cast = decodeCast(json.optJSONArray("cast"))
                )
            }
            else -> Screen.Home
        }
    } catch (t: Throwable) {
        Screen.Home
    }
}

internal fun encodeTarget(target: StreamsTarget): JSONObject = JSONObject().apply {
    put("contentType", target.contentType)
    put("streamId", target.streamId)
    put("title", target.title)
    put("displayName", target.displayName)
    target.season?.let { put("season", it) }
    target.episode?.let { put("episode", it) }
    put("resumePositionMs", target.resumePositionMs)
    target.totalEpisodesInSeason?.let { put("totalEpisodesInSeason", it) }
    target.runtimeMinutes?.let { put("runtimeMinutes", it) }
    target.year?.let { put("year", it) }
    if (target.startFromBeginning) put("startFromBeginning", true)
    if (target.randomEpisodes) put("randomEpisodes", true)
    // Binge continuation survives a restore for the same reason it rides the
    // target at all: the picker orders by it (audit S-F5).
    target.bingeGroup?.let { put("bingeGroup", it) }
    target.bingeAddonName?.let { put("bingeAddonName", it) }
}

internal fun decodeTarget(json: JSONObject): StreamsTarget? = try {
    StreamsTarget(
        contentType = json.optString("contentType", "movie"),
        streamId = json.optString("streamId"),
        title = json.optString("title"),
        displayName = json.optString("displayName"),
        season = json.optNullableInt("season"),
        episode = json.optNullableInt("episode"),
        resumePositionMs = json.optLong("resumePositionMs", 0L),
        totalEpisodesInSeason = json.optNullableInt("totalEpisodesInSeason"),
        runtimeMinutes = json.optNullableInt("runtimeMinutes"),
        year = json.optNullableInt("year"),
        startFromBeginning = json.optBoolean("startFromBeginning", false),
        randomEpisodes = json.optBoolean("randomEpisodes", false),
        bingeGroup = json.optNullableString("bingeGroup"),
        bingeAddonName = json.optNullableString("bingeAddonName")
    )
} catch (t: Throwable) {
    null
}

internal fun decodeCast(array: JSONArray?): List<TmdbCastMember> {
    if (array == null) return emptyList()
    return try {
        buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                add(
                    TmdbCastMember(
                        id = obj.optInt("id"),
                        name = obj.optString("name"),
                        character = obj.optNullableString("character"),
                        profilePath = obj.optNullableString("profilePath")
                    )
                )
            }
        }
    } catch (t: Throwable) {
        emptyList()
    }
}

/**
 * How far from Home a screen sits, used only to pick the direction of the
 * screen transition: a deeper target slides in from the trailing edge, a
 * shallower one slides back out. Equal depths crossfade, which is the honest
 * answer for the handful of moves that are sideways rather than in or out
 * (Settings -> Add-ons, Home -> Search vs Home -> Library).
 *
 * Deliberately a fixed table rather than a walk of the returnTo chain: the
 * chain is exact for the screens that carry a returnTo, but ProfileEdit,
 * Addons and the entry picker are reached in more than one way, and inferring
 * direction from an equality check on screens that hold lists and nested
 * screens would misfire more often than a small, readable table does.
 */
internal val Screen.navDepth: Int
    get() = when (this) {
        is Screen.Home -> 0
        is Screen.Search,
        is Screen.Library,
        is Screen.Guide,
        is Screen.Settings,
        is Screen.Simkl,
        is Screen.Trakt,
        is Screen.BingeCat,
        is Screen.ProfilePicker,
        is Screen.Detail,
        is Screen.CatalogGrid,
        is Screen.KBFolder,
        is Screen.Addons -> 1
        // The Catalog Builder is the one screen reached THROUGH Add-ons, so it
        // slides in from the trailing edge like any other move forward. A
        // shallower depth here (Add-ons is 1) would have made it animate like
        // a step BACK to the Add-ons screen it is sitting on top of.
        is Screen.CatalogBuilder -> 2
        // Reached through Settings, so it slides forward like the builder.
        is Screen.Stats -> 2
        is Screen.History -> 2
        is Screen.Remote -> 2
        // Reached through Settings or Library, so it slides forward like the
        // stats page does.
        is Screen.YearReview -> 2
        // The public-lists browser is also reached through Settings (one row
        // per vendor), so it slides in from the trailing edge for the same
        // reason.
        is Screen.PublicLists -> 2
        // Reached through the guide's header, one step into Live TV.
        is Screen.Sports -> 2
        is Screen.ProfileEdit,
        is Screen.Actor,
        is Screen.Studio,
        is Screen.Decade,
        is Screen.Tag,
        is Screen.Collection,
        is Screen.Streams -> 2
        is Screen.Player -> 3
    }

internal fun Screen.typeName(): String = when (this) {
    is Screen.Home -> "home"
    is Screen.ProfilePicker -> "profilePicker"
    is Screen.ProfileEdit -> "profileEdit"
    is Screen.Addons -> "addons"
    is Screen.CatalogBuilder -> "catalogBuilder"
    is Screen.Search -> "search"
    is Screen.Simkl -> "simkl"
    is Screen.Trakt -> "trakt"
    is Screen.BingeCat -> "bingecat"
    is Screen.PublicLists -> "publicLists"
    is Screen.Guide -> "guide"
    is Screen.Sports -> "sports"
    is Screen.Library -> "library"
    is Screen.Settings -> "settings"
    is Screen.Remote -> "remote"
    is Screen.Stats -> "stats"
    is Screen.History -> "history"
    is Screen.YearReview -> "yearReview"
    is Screen.Detail -> "detail"
    is Screen.Actor -> "actor"
    is Screen.Studio -> "studio"
    is Screen.Decade -> "decade"
    is Screen.Tag -> "tag"
    is Screen.Collection -> "collection"
    is Screen.CatalogGrid -> "catalogGrid"
    is Screen.KBFolder -> "kbFolder"
    is Screen.Streams -> "streams"
    is Screen.Player -> "player"
}

internal fun JSONObject.optNullableString(key: String): String? =
    if (has(key) && !isNull(key)) optString(key) else null

internal fun JSONObject.optNullableInt(key: String): Int? =
    if (has(key) && !isNull(key)) optInt(key) else null

internal fun streamNavigationKey(contentType: String, streamId: String): String {
    val normalizedType = when (contentType.lowercase()) {
        "tv", "show", "series" -> "series"
        else -> contentType.lowercase()
    }
    return "$normalizedType:$streamId"
}

// A player can be reopened from a picker after source switching. Never keep a
// picker or player in the back chain, and consume one-shot detail targets before
// showing that detail screen again. The depth guard also protects restored state
// from malformed/cyclic return chains.
//
// The one player that IS a destination: the copy an actor tap in the player
// overlay leaves behind (`Screen.Player.fromActorReturn`). It carries the
// position the tap saved precisely so backing out of the actor page lands back
// on that playback - paused over its overlay - rather than on the screen under
// it. Collapsing it like every other player is what dropped the viewer on the
// detail screen instead. A player that was not launched this way is unchanged.
internal fun stableBackDestination(screen: Screen, depth: Int = 0): Screen {
    if (depth >= MAX_RETURN_DEPTH + 2) return Screen.Home
    return when (screen) {
        is Screen.Streams -> stableBackDestination(screen.returnTo, depth + 1)
        is Screen.Player ->
            if (screen.fromActorReturn) screen
            else stableBackDestination(screen.returnTo, depth + 1)
        is Screen.Detail -> screen.copy(pendingTarget = null)
        else -> screen
    }
}

internal fun restoredStreamTitle(
    displayName: String,
    season: Int?,
    episode: Int?,
    episodeTitle: String?
): String {
    val episodeMarker = if (season != null && episode != null) {
        "$displayName S$season E$episode"
    } else {
        displayName
    }

    return episodeTitle
        ?.trim()
        ?.takeIf { it.isNotBlank() }
        ?.let { "$episodeMarker • $it" }
        ?: episodeMarker
}
