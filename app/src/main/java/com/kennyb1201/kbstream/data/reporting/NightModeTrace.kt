package com.kennyb1201.kbstream.data.reporting

/**
 * Appearance C2: the latest Night Mode proof line for the diagnostics paste.
 *
 * A leaf ring, like [PlaybackEngineTrace]: the player activities note the same
 * line they show in INFO, and [Diagnostics] appends it without importing the
 * player package. Only one line (the active/latest session) is kept.
 */
internal object NightModeTrace {

    @Volatile
    private var line: String? = null

    fun note(value: String) {
        val trimmed = value.trim()
        if (trimmed.isNotEmpty()) line = trimmed
    }

    fun line(): String? = line

    fun reset() {
        line = null
    }
}
