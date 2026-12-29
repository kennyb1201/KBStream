package com.kennyb1201.kbstream.data.simkl

/**
 * Simkl's five list statuses and the pure rules for writing them
 * (spec 2026-12-16, F1).
 *
 * Kept free of Android so the JVM harness can pin the movie/hold rule, the
 * silent-downgrade check and the queue's latest-wins coalescing.
 */
object SimklStatusRules {

    const val WATCHING = "watching"
    const val PLANT_TO_WATCH = "plantowatch"
    const val HOLD = "hold"
    const val DROPPED = "dropped"
    const val COMPLETED = "completed"

    /** The statuses `POST /sync/add-to-list` accepts from this app. */
    val writableStatuses: Set<String> = setOf(
        WATCHING,
        PLANT_TO_WATCH,
        HOLD,
        DROPPED
    )

    /** Completed is written through the history leg, never add-to-list. */
    const val COMPLETED_IS_HISTORY_PATH = true

    /** True for a status this app sends through the status write path. */
    fun isWritableStatus(status: String?): Boolean =
        status?.trim()?.lowercase() in writableStatuses

    /** True when the title is a movie. */
    fun isMovie(mediaType: String?): Boolean =
        mediaType?.trim()?.lowercase() == "movie"

    /**
     * Movies have no hold status on Simkl: the API silently accepts it or
     * ignores it. Never offer or send a movie hold.
     */
    fun allowsStatus(mediaType: String?, status: String?): Boolean {
        val normalized = status?.trim()?.lowercase() ?: return false
        if (normalized !in writableStatuses) return false
        if (isMovie(mediaType) && normalized == HOLD) return false
        if (isMovie(mediaType) && normalized == WATCHING) return false
        return true
    }

    /** Statuses offered in the Detail status section, in display order. */
    fun statusOptions(mediaType: String?): List<String> =
        if (isMovie(mediaType)) {
            listOf(COMPLETED, PLANT_TO_WATCH, DROPPED)
        } else {
            listOf(WATCHING, PLANT_TO_WATCH, HOLD, DROPPED, COMPLETED)
        }

    /** The row label for a status value. */
    fun label(status: String): String = when (status.trim().lowercase()) {
        WATCHING -> "Watching"
        PLANT_TO_WATCH -> "Plan to Watch"
        HOLD -> "On Hold"
        DROPPED -> "Dropped"
        COMPLETED -> "Completed"
        else -> status
    }

    /** The diagnostic/suppression word for a status. */
    fun reasonWord(status: String?): String? = when (status?.trim()?.lowercase()) {
        HOLD -> "hold"
        DROPPED -> "dropped"
        else -> null
    }

    /**
     * True when [response] proves the sent status did NOT land.
     *
     * Simkl silently downgrades a still-airing show sent `completed` to
     * `watching`/`plantowatch`. A returned `to` that differs from the status
     * sent is therefore a refusal, not a success. An empty/unparsed response
     * keeps the old "2xx at its word" behaviour unless `not_found` says
     * otherwise.
     */
    fun statusLanded(response: SimklAddToListResponse?, sentTo: String): Boolean {
        if (response == null) return true
        if (response.notFound?.hasAny == true) return false
        val added = response.added
        if (added == null || !added.hasAny) return response.notFound?.hasAny != true
        val returned = (added.movies + added.shows)
            .mapNotNull { it.to?.trim()?.lowercase() }
        if (returned.isEmpty()) return true
        return returned.any { it == sentTo.trim().lowercase() }
    }

    /** True when a status value is rejected for the media type. */
    fun rejectedMovieHold(mediaType: String?, status: String?): Boolean =
        isMovie(mediaType) && status?.trim()?.lowercase() == HOLD

    /**
     * The suppression keys for one title, matching Home's namespaced
     * `parent:<type>:<namespace>:<id>` card identity forms so a suppression
     * written from Detail or a shelf hits the same cards. A tmdb id and a
     * simkl id can share the same number without being the same title.
     */
    fun suppressionKeys(
        mediaType: String?,
        imdbId: String? = null,
        tmdbId: Int? = null,
        simklId: Int? = null,
        title: String? = null
    ): Set<String> {
        val type = if (isMovie(mediaType)) "movie" else "series"
        val keys = linkedSetOf<String>()
        imdbId?.trim()?.takeIf { it.startsWith("tt") }?.let { keys += "parent:$type:$it" }
        tmdbId?.takeIf { it > 0 }?.let { keys += "parent:$type:tmdb:$it" }
        simklId?.takeIf { it > 0 }?.let { keys += "parent:$type:simkl:$it" }
        val name = title?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
        if (keys.isEmpty() && name != null) keys += "title:$type:$name"
        return keys
    }
}

/** One title's status write, as the queue and UI carry it. */
data class SimklStatusWrite(
    val mediaType: String,
    val imdbId: String?,
    val tmdbId: Int?,
    val simklId: Int?,
    val title: String?,
    val year: Int?,
    val to: String
)
