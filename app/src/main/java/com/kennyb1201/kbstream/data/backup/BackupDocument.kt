package com.kennyb1201.kbstream.data.backup

import org.json.JSONArray
import org.json.JSONObject

/**
 * The backup document's shape and its validation, without Android in them
 * (release blocker spec 2026-12-11, F3 and F5).
 *
 * Export writes version 2: the profile the backup belongs to, the sections it
 * carries, and the sections it deliberately does not. Import validates the
 * WHOLE document before anything is cleared - rows, sections, profile identity -
 * because "refused" has to mean nothing changed, and a half-parsed file that
 * cleared the library first is the failure this class exists to stop.
 *
 * Deliberately no Room and no Context: a JVM test can pin the empty-history
 * distinction, the unreadable-row refusal, the excluded sections and the
 * profile mismatch without a device.
 */
internal object BackupDocument {

    const val APP = "kbstream"
    const val VERSION = 2

    /** The word "complete" is earned by a household export only. */
    const val SCOPE_PROFILE = "profile"
    const val SCOPE_HOUSEHOLD = "household"

    /**
     * Sections a backup must NEVER carry, and an imported file must never
     * contain: the tracker grants are account credentials that arrive by an
     * OAuth round trip on the device that will use them. A file with one of
     * these is refused rather than silently stripped - a document claiming to
     * carry secrets this build never writes is not one this build wrote.
     *
     * `api_keys` and `profiles` LEFT this set on 2026-12-12. They used to be
     * excluded as credentials, and the result was a backup that could not
     * restore a device: the profile list was missing, and the API keys were
     * masked in Settings, so there was no way to carry them across by hand -
     * the field report was "backup export says no profile included". A backup is
     * the user's own file (encrypted unless they explicitly chose otherwise),
     * so it carries both. The profile BLOB carries PIN hashes with it; that is
     * the point of restoring the profile, and the plaintext-export warning names
     * it.
     */
    val EXCLUDED_SECTIONS = setOf(
        "simkl_auth",
        "simkl_link",
        "trakt_auth",
        "bingecat_auth",
        "kitsu_auth",
        "mal_auth",
        "anilist_auth"
    )

    /** The identity block the document carries. */
    data class ProfileInfo(
        val id: String?,
        val name: String?,
        val kids: Boolean
    )

    /** A parsed document, validated and still in JSON. */
    data class Parsed(
        val version: Int,
        val scope: String,
        val profile: ProfileInfo,
        val historyRows: List<JSONObject>,
        val watchedRows: List<JSONObject>,
        val sections: List<Pair<String, JSONObject>>,
        val playerPrefs: JSONObject?,
        val addonsJson: String?,
        val watchedOverrides: List<String>,
        val droppedHistory: Int,
        val droppedWatched: Int
    )

    /** A document this importer refuses, with the sentence the screen shows. */
    class Malformed(message: String) : Exception(message)

    /**
     * Reads and validates [text].
     *
     * The empty-history rule (F5): an ARRAY with no rows is a legitimate empty
     * library and restores as one; a MISSING array is a malformed file and is
     * refused. The >50%-unreadable refusal only applies when rows exist.
     */
    fun parse(text: String): Parsed {
        val json = runCatching { JSONObject(text.trim()) }
            .getOrElse { throw Malformed("Not a valid backup file") }

        if (json.optString("app") != APP) {
            throw Malformed("This file is not a KBStream backup")
        }
        val version = json.optInt("version", 1)
        if (version > VERSION) {
            throw Malformed(
                "This backup was made by a newer version of KBStream (v$version). " +
                    "Update the app, then try again."
            )
        }

        val historyArr = json.optJSONArray("watchHistory")
            ?: throw Malformed(
                "This backup file is missing its watch history and was not imported"
            )
        val parsedRows = (0 until historyArr.length()).mapNotNull { index ->
            historyArr.optJSONObject(index)
        }
        if (parsedRows.size != historyArr.length()) {
            throw Malformed(
                "This backup's watch history is unreadable and nothing was imported. " +
                    "Your library is unchanged."
            )
        }
        val historyRows = parsedRows.filter { row ->
            row.optString("id").isNotBlank() && row.optString("parentId").isNotBlank()
        }
        val droppedHistory = parsedRows.size - historyRows.size
        if (parsedRows.isNotEmpty()) {
            if (historyRows.isEmpty()) {
                throw Malformed(
                    "This backup's watch history is unreadable and nothing was imported. " +
                        "Your library is unchanged."
                )
            }
            if (droppedHistory > parsedRows.size / 2) {
                throw Malformed(
                    "This backup's watch history is damaged ($droppedHistory of " +
                        "${parsedRows.size} entries unreadable) and nothing was imported. " +
                        "Your library is unchanged."
                )
            }
        }

        val watchedArr = json.optJSONArray("watchedStatus")
            ?: throw Malformed(
                "This backup file is missing its watched markers and was not imported"
            )
        val parsedWatched = (0 until watchedArr.length()).mapNotNull { index ->
            watchedArr.optJSONObject(index)
        }
        if (parsedWatched.size != watchedArr.length()) {
            throw Malformed(
                "This backup's watched markers are unreadable and nothing was imported. " +
                    "Your library is unchanged."
            )
        }
        val watchedRows = parsedWatched.filter { row -> row.optString("key").isNotBlank() }
        val droppedWatched = parsedWatched.size - watchedRows.size
        if (parsedWatched.isNotEmpty() && watchedRows.isEmpty()) {
            throw Malformed(
                "This backup's watched markers are unreadable and nothing was imported. " +
                    "Your library is unchanged."
            )
        }

        val profileJson = json.optJSONObject("profile")
        val profile = ProfileInfo(
            id = profileJson?.optString("id")?.takeIf { it.isNotBlank() },
            name = profileJson?.optString("name")?.takeIf { it.isNotBlank() },
            kids = profileJson?.optInt("kidsMaxAge", -1)?.let { it >= 0 } ?: false
        )
        val scope = json.optString("scope", SCOPE_PROFILE)
            .takeIf { it == SCOPE_HOUSEHOLD } ?: SCOPE_PROFILE

        val sections = ArrayList<Pair<String, JSONObject>>()
        val sectionsArr = json.optJSONArray("sections")
        if (sectionsArr != null) {
            for (index in 0 until sectionsArr.length()) {
                val entry = sectionsArr.optJSONObject(index)
                    ?: throw Malformed("This backup's settings are unreadable and nothing was imported.")
                val key = entry.optString("key").trim()
                if (key.isEmpty()) {
                    throw Malformed("This backup's settings are unreadable and nothing was imported.")
                }
                if (key in EXCLUDED_SECTIONS) {
                    throw Malformed(
                        "This backup carries a credential section this app never writes " +
                            "($key) and was not imported. Nothing changed."
                    )
                }
                val payload = entry.optJSONObject("payload")
                    ?: throw Malformed("This backup's settings are unreadable and nothing was imported.")
                sections += key to payload
            }
        }

        val prefs = json.optJSONObject("prefs")
        val overrides = ArrayList<String>()
        prefs?.optJSONArray("watchedOverrides")?.let { arr ->
            for (index in 0 until arr.length()) {
                arr.optString(index).takeIf { it.isNotBlank() }?.let { overrides += it }
            }
        }

        return Parsed(
            version = version,
            scope = scope,
            profile = profile,
            historyRows = historyRows,
            watchedRows = watchedRows,
            sections = sections,
            playerPrefs = prefs?.optJSONObject("player"),
            addonsJson = prefs?.let { if (it.has("addons")) it.optString("addons") else null },
            watchedOverrides = overrides,
            droppedHistory = droppedHistory,
            droppedWatched = droppedWatched
        )
    }

    /**
     * The sentence the confirmation screen names when the backup is not for
     * the active profile, or null when it is.
     *
     * A kid reading an adult backup is the case that matters: the restore
     * carries watched state and preferences, and only add-ons were ever
     * blocked. The import still allows it, but never silently - the tap on the
     * confirmation is the explicit override.
     */
    fun mismatch(parsed: Parsed, activeId: String?, activeName: String?, activeKids: Boolean): String? {
        val backupName = parsed.profile.name?.takeIf { it.isNotBlank() }
        val target = activeName?.takeIf { it.isNotBlank() } ?: "this profile"
        if (parsed.profile.id == null) {
            return "This backup has no profile identity. Import it into $target?"
        }
        if (parsed.profile.id == activeId && parsed.profile.kids == activeKids) return null
        val source = backupName ?: "another profile"
        val kidsNote = if (parsed.profile.kids) " (kids)" else ""
        return "This backup is for $source$kidsNote. Import into $target?"
    }

    /** A section this importer applies through the sync builders. */
    fun sectionKeys(parsed: Parsed): List<String> = parsed.sections.map { it.first }

    /** Serializes one row without the resume URL (F3: stale signed URLs are credentials). */
    fun stripStreamUrl(row: JSONObject): JSONObject {
        if (row.has("streamUrl")) row.remove("streamUrl")
        return row
    }

    /** Whether every row in [rows] survives [required] being present and non-blank. */
    fun validRows(rows: JSONArray, required: List<String>): Boolean =
        (0 until rows.length()).all { index ->
            val row = rows.optJSONObject(index) ?: return@all false
            required.all { field -> row.optString(field).isNotBlank() }
        }
}
