package com.kennyb1201.kbstream.ui.streams

import java.util.concurrent.ConcurrentHashMap

/**
 * SourcePicker Batch G2: the place a viewer left the picker when they pressed a
 * row. Back out of the player re-enters this target's picker, so the tab, the
 * list scroll and the focused row are restored from here.
 *
 * The key is profile-stamped: a profile switch mid-flight can never restore the
 * departed profile's place. Entries are short-lived and consumed once.
 */
internal data class PickerReturnState(
    val selectedAddonName: String?,
    val scrollIndex: Int,
    val scrollOffset: Int,
    val focusedRowKey: String?
)

internal object SourcePickerReturnMemory {

    const val MAX_AGE_MS = 5 * 60 * 1000L

    private data class Entry(val state: PickerReturnState, val savedAtMs: Long)

    private val entries = ConcurrentHashMap<String, Entry>()

    fun key(
        profileId: String?,
        contentType: String,
        streamId: String,
        season: Int?,
        episode: Int?
    ): String = listOf(
        profileId?.takeIf { it.isNotBlank() } ?: "guest",
        contentType,
        streamId,
        season?.toString() ?: "-",
        episode?.toString() ?: "-"
    ).joinToString("|")

    fun save(
        key: String,
        state: PickerReturnState,
        nowMs: Long = System.currentTimeMillis()
    ) {
        entries[key] = Entry(state, nowMs)
    }

    fun consume(
        key: String,
        nowMs: Long = System.currentTimeMillis()
    ): PickerReturnState? {
        val entry = entries.remove(key) ?: return null
        if (nowMs - entry.savedAtMs > MAX_AGE_MS) return null
        return entry.state
    }

    fun clear(key: String) {
        entries.remove(key)
    }

    /** Tests only: drop every remembered place. */
    internal fun clearAll() {
        entries.clear()
    }
}

/**
 * SourcePicker Batch G1/G3 pure focus arithmetic: the row a page jump targets
 * and the named neighbour focus lands on when a filter removes the focused row.
 */
internal object SourcePickerFocusRules {

    /** Page jump keeps one row of context at the top and clamps to the list. */
    fun pageJumpTarget(
        currentIndex: Int,
        pageSize: Int,
        total: Int,
        forward: Boolean
    ): Int? {
        if (total <= 0) return null
        val step = pageSize.coerceAtLeast(1)
        val target = if (forward) currentIndex + step else currentIndex - step
        return target.coerceIn(0, total - 1)
    }

    /**
     * The row focus must land on after the list changed. If the focused key is
     * still present it stays put; if it was filtered out, focus lands on the next
     * row at the old position, else the previous row, else the last row.
     */
    fun neighbourKey(
        oldKeys: List<String>,
        focusedKey: String?,
        newKeys: List<String>
    ): String? {
        if (newKeys.isEmpty()) return null
        if (focusedKey != null && focusedKey in newKeys) return focusedKey
        val oldIndex = focusedKey?.let { oldKeys.indexOf(it) }?.takeIf { it >= 0 }
            ?: return newKeys.firstOrNull()
        return newKeys.getOrNull(oldIndex)
            ?: newKeys.getOrNull(oldIndex - 1)
            ?: newKeys.lastOrNull()
    }
}
