package com.kennyb1201.kbstream.ui.streams

import com.kennyb1201.kbstream.data.addon.Stream

/**
 * The LazyColumn keys for the Sources picker's rows.
 *
 * A row's natural key is its content. Two sources with identical metadata are
 * therefore the same key, and a lazy list refuses a duplicate key by throwing
 * `IllegalArgumentException` - which is the reported crash. That state is
 * reachable: the picker is documented to show dead placeholder streams with
 * blank URLs, and [com.kennyb1201.kbstream.domain.streamengine.StreamDedup]
 * deliberately leaves hash-less streams alone (it falls back to list position
 * as identity), so two fully blank placeholders survive dedup with the
 * identical key `"||||"`.
 *
 * A repeat gets a counter suffix, and only a repeat does: the first source
 * with a key keeps it, the second is `#2`, the third `#3`, and so on.
 *
 * The whole list is built at once rather than counted inside the item key
 * lambda. A lazy list queries that lambda repeatedly and out of order - it
 * rebuilds a key index for the visible window on every measure - so a counter
 * living there would hand one source a different key on the next pass, or the
 * same key to two sources, which is the crash it was meant to fix. Here every
 * position owns its key for as long as this exact list is composed, and the
 * keys stay content-derived rather than positional, so focus still follows a
 * card across a rank reorder.
 */
internal data class VisibleKeyBuild(
    val keys: List<String>,
    val paired: Boolean,
    val fallbackCount: Int,
    val byIdentityCount: Int,
    val repeatCount: Int,
    val duplicateAvoided: Int
) {
    /** One bounded picker diagnostics line; counts and path words only. */
    val diagnostics: String =
        "picker.keys total=${keys.size} pairing=${if (paired) "paired" else "fallback"} " +
            "duplicate-avoided=$duplicateAvoided fallback=$fallbackCount " +
            "byIdentity=$byIdentityCount repeat=$repeatCount"
}

internal object StreamItemKeys {

    /**
     * SourcePicker duplicate-key fix (Batch A1/A2/B1): the one TV+phone key
     * builder over [visible] rows.
     *
     * The key choice is deterministic for the same visible list. When the
     * published [presentation] snapshot is valid for [currentStreams], its
     * per-row key is used only if it agrees with that deterministic choice;
     * stale, mismatched or subset rows fall back to the same content-derived
     * keys. Every key is inserted into [used], so a fallback, a stale
     * presentation, a same-instance repeat and duplicate sourceKey twins are
     * all suffixed until distinct. The list cannot produce a duplicate lazy
     * key by construction.
     */
    fun visible(
        visible: List<Stream>,
        currentStreams: List<Stream>,
        presentation: PickerPresentation
    ): VisibleKeyBuild {
        val paired = presentation.matchesPairing(currentStreams)
        val byIdentity = if (paired) {
            java.util.IdentityHashMap<Stream, String>().also { map ->
                presentation.snapshotRows.forEachIndexed { index, row ->
                    presentation.rowKeys.getOrNull(index)?.let { key -> map[row] = key }
                }
            }
        } else {
            null
        }
        val used = HashSet<String>()
        val keys = ArrayList<String>(visible.size)
        var fallbackCount = 0
        var byIdentityCount = 0
        var repeatCount = 0
        var duplicateAvoided = 0
        visible.forEach { row ->
            val base = base(row)
            var count = 1
            var candidate = base
            while (!used.add(candidate)) {
                count++
                repeatCount++
                duplicateAvoided++
                candidate = "$base#$count"
            }
            keys += candidate
            val snapshotKey = byIdentity?.get(row)
            if (snapshotKey != null && snapshotKey == candidate) {
                byIdentityCount++
            } else {
                fallbackCount++
            }
        }
        return VisibleKeyBuild(
            keys = keys,
            paired = paired,
            fallbackCount = fallbackCount,
            byIdentityCount = byIdentityCount,
            repeatCount = repeatCount,
            duplicateAvoided = duplicateAvoided
        )
    }

    /** One unique, content-derived key per source, in list order. */
    fun of(streams: List<Stream>): List<String> {
        val seen = mutableMapOf<String, Int>()
        return streams.map { stream ->
            val base = base(stream)
            val count = (seen[base] ?: 0) + 1
            seen[base] = count
            if (count == 1) base else "$base#$count"
        }
    }

    /**
     * The key a source has when nothing else in the list shares it: the same
     * metadata the picker's rows are built from, joined so that two streams
     * with equal fields produce the same string.
     */
    fun base(stream: Stream): String {
        stream.sourceKey?.takeIf { it.isNotBlank() }?.let { return it }
        val core = listOf(
            stream.url.orEmpty(),
            stream.title.orEmpty(),
            stream.name.orEmpty(),
            stream.infoHash.orEmpty(),
            stream.fileIdx?.toString().orEmpty()
        ).joinToString("|")
        // SourcePicker Batch G3: rows that differ only in the fields the card
        // paints (description, audio track, external link) are different rows
        // and must not swap focus identity when a rank re-sort moves them.
        // Blank extras keep the historical five-field key byte-identical.
        val extras = listOf(
            stream.description.orEmpty(),
            stream.audioUrl.orEmpty(),
            stream.externalUrl.orEmpty()
        )
        return if (extras.any { it.isNotEmpty() }) {
            (listOf(core) + extras).joinToString("|")
        } else {
            core
        }
    }
}
