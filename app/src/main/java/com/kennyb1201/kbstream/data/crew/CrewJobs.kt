package com.kennyb1201.kbstream.data.crew

import java.util.Locale

/**
 * The one canonical crew-job table (Actor B, sharing Player A9).
 *
 * Director stays exact; the full TMDB writing family canonicalizes to Writer
 * for selection and identity. Department-only strays such as Assistant
 * Director, Novel, and Script Supervisor are not in this table, so no surface
 * can silently show them under DIRECTING & WRITING as an unlabelled row.
 */
internal val CANONICAL_CREW_JOB_ORDER = listOf(
    "Director",
    "Writer",
    "Creator",
    "Producer",
    "Executive Producer",
    "Composer"
)

/** The two jobs the Actor filmography's DIRECTING & WRITING rail draws. */
internal val ACTOR_CREW_JOB_ORDER = listOf("Director", "Writer")

/** TMDB's writing family. The single definition every consumer reads. */
private val WRITER_FAMILY_JOBS = setOf(
    "writer",
    "screenplay",
    "story",
    "screenstory",
    "teleplay",
    "story by",
    "screenplay by",
    "written by"
)

internal fun isWriterFamilyJob(raw: String?): Boolean =
    raw?.trim()?.lowercase(Locale.US)?.let { it in WRITER_FAMILY_JOBS } == true

/** Maps one raw TMDB job onto its canonical label, preserving unknown jobs. */
internal fun canonicalCrewJob(raw: String?): String? {
    val job = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    if (job.equals("Director", ignoreCase = true)) return "Director"
    if (isWriterFamilyJob(job)) return "Writer"
    return CANONICAL_CREW_JOB_ORDER.firstOrNull { it.equals(job, ignoreCase = true) } ?: job
}

/** Canonical job if the Actor page draws it; null excludes a department stray. */
internal fun canonicalFilmographyCrewJob(raw: String?): String? =
    canonicalCrewJob(raw)?.takeIf { it in ACTOR_CREW_JOB_ORDER }
