package com.kennyb1201.kbstream.ui.player

/**
 * The two playback engines, as the one thing the cross-engine rule needs to name
 * (spec 2026-12-14, F1/F1b).
 */
internal enum class PlaybackEngineKind(val id: String) {
    EXO("exo"),
    MPV("mpv");

    /** The engine to try when this one cannot open the link. */
    fun other(): PlaybackEngineKind = if (this == EXO) MPV else EXO

    companion object {
        /** The extra's value, as a kind; anything else is "no attempt yet". */
        fun parse(raw: String?): PlaybackEngineKind? {
            val trimmed = raw?.trim()?.lowercase() ?: return null
            return entries.firstOrNull { it.id == trimmed }
        }
    }
}

/**
 * One link, two engines (spec 2026-12-14, F1/F1b).
 *
 * An open failure in one engine is not proof the source is dead. The field
 * report is the proof: "it says it can't play on Exo but then it does", and the
 * 11:08 paste's MPV open failure on a tb-cdn edge followed by Exo playing the
 * same kind of row. Both engines read the SAME launch payload (`sources_json`,
 * the position and the headers travel whichever way the handoff goes), so the
 * other engine can be given the very link the first one refused - and the row is
 * only abandoned when neither engine can open it.
 *
 * The rule is deliberately one-shot per link. The extra
 * [EXTRA_ENGINE_ALREADY_TRIED] rides the handoff and names the engine that has
 * already had this URL; the engine that receives it therefore never hands the
 * same row back, which is what keeps two engines from bouncing a dead link
 * between themselves.
 */
internal object CrossEngineRetry {

    /**
     * The handoff extra: the engine that has already tried the URL in flight.
     *
     * Read by the receiving engine, and cleared by both engines whenever the
     * source changes - the marker is about ONE link, not the session.
     */
    const val EXTRA_ENGINE_ALREADY_TRIED = "cross_engine_from"

    /**
     * Whether [own] may hand this link to the other engine.
     *
     * False when the other engine has already had it ([alreadyTried]), which is
     * exactly the arrival case: the session must walk on to another source
     * instead of crossing back.
     */
    fun mayCross(own: PlaybackEngineKind, alreadyTried: PlaybackEngineKind?): Boolean =
        alreadyTried != own.other()

    /** One engine's attempt, in the paste's spelling: `engine=mpv fail ms=1716`. */
    fun attempt(engine: PlaybackEngineKind, ok: Boolean, ms: Long): String =
        "engine=${engine.id} ${if (ok) "ok" else "fail"} ms=${ms.coerceAtLeast(0L)}"

    /**
     * The whole per-source story in one line, for the paste: every attempt this
     * source has had, in the order they were made.
     *
     * `engine=mpv fail ms=1716 -> engine=exo ok ms=980` is what F1's pin asks a
     * capture to be able to read: which engine refused the link, and whether the
     * next one saved it.
     */
    fun line(attempts: List<String>): String = attempts.joinToString(" -> ")
}
