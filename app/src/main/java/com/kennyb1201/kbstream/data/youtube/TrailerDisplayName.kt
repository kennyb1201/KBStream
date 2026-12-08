package com.kennyb1201.kbstream.data.youtube

/**
 * What the player's own overlay calls a trailer (2026-12-07).
 *
 * The overlay used to read the bare word "Trailer" for every session, because
 * that is what `DetailTrailerLaunch.intent` put in `item_name` - and the field
 * report was exactly that: a two-minute clip titled "Trailer" tells the viewer
 * nothing about which of a title's four videos is playing. TMDB already names
 * its videos ("Official Trailer 2", "Teaser"), so the name is composed here.
 *
 * Pure, and in its own file, so every branch is pinned by a unit test without a
 * player, an intent or a screen:
 *
 *  - title and video name -> `<Title> — <video name>`, unless the video name
 *    already contains the title (TMDB often titles it "Dune: Part Two -
 *    Trailer"), where the video name alone is the whole answer;
 *  - title only -> `<Title> — Trailer`;
 *  - video name only -> the video name (a caller with no title in hand still
 *    names the video it plays);
 *  - neither -> "Trailer", the last-resort fallback.
 *
 * Whitespace is trimmed and blank counts as absent. A `Teaser` / `Clip` /
 * `Featurette` keeps its own name - the word "Trailer" is only appended when
 * there is no video name to use, so a teaser is never relabelled as one.
 *
 * Presentation only: the name does NOT make the session a playback session. The
 * history / resume / Continue Watching / scrobble gates key on a blank parent
 * id, which the launch still never sets.
 */
object TrailerDisplayName {

    const val FALLBACK = "Trailer"

    fun of(titleName: String?, videoName: String?): String {
        val title = titleName?.trim()?.takeIf { it.isNotEmpty() }
        val video = videoName?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            title != null && video != null ->
                if (video.contains(title, ignoreCase = true)) video else "$title — $video"

            title != null -> "$title — $FALLBACK"
            video != null -> video
            else -> FALLBACK
        }
    }
}
