package com.kennyb1201.kbstream.data.reporting

import java.nio.charset.StandardCharsets

/**
 * One named block of the diagnostics report, as the clipboard budget sees it.
 *
 * The report is built as an ordered list of these so a section can be trimmed
 * as a unit. [protected] sections are the ones a diagnosis is read for FIRST -
 * the build/profile/time header, the leg meters and the Simkl read-park block -
 * and they are never shortened (spec 2026-12-01, the clipboard budget).
 */
internal data class DiagnosticsSection(
    val name: String,
    val protected: Boolean,
    val lines: List<String>
)

/**
 * The report's sections, written through the same `appendLine` shape the old
 * `StringBuilder` had, so every existing call site stays as it was.
 *
 * Sections are declared by [begin]; lines land in the newest one. The full text
 * is the concatenation of every line with its newline, byte-for-byte what the
 * `StringBuilder` produced before the clipboard budget existed - the file and
 * the logcat mirror depend on that.
 */
internal class DiagnosticsSections {

    private val names = mutableListOf<String>()
    private val protectedFlags = mutableListOf<Boolean>()
    private val bodies = mutableListOf<MutableList<String>>()

    /** Starts a new section. Every append after this lands in it. */
    fun begin(name: String, protected: Boolean = false) {
        names += name
        protectedFlags += protected
        // add(), not +=: a MutableList<String> is also an Iterable<String>, so
        // the compound assignment is ambiguous here.
        bodies.add(mutableListOf())
    }

    fun appendLine(line: String) {
        bodies.last().add(line)
    }

    fun sections(): List<DiagnosticsSection> =
        names.indices.map { index ->
            DiagnosticsSection(
                name = names[index],
                protected = protectedFlags[index],
                lines = bodies[index].toList()
            )
        }

    fun fullText(): String = DiagnosticsClipboard.fullText(sections())

    override fun toString(): String = fullText()
}

/**
 * The clipboard half of COPY DIAGNOSTICS: bound the text, never the report.
 *
 * Field report (2026-12-01, build 0.9.610, a 1.5 MB report): the press said
 * `copy failed: android.os.TransactionTooLargeException: data parcel size
 * 1540896 bytes`. The copy told the truth - it never claimed a copy it did not
 * make - but a truthful failure is not a paste. Android's Binder transaction
 * buffer is about 1 MB, so the clipboard is not the bug: the text handed to it
 * was simply too big to carry.
 *
 * So the clipboard gets a BOUNDED rendering and everything else keeps the full
 * one:
 *
 *  - the saved file and the logcat mirror are still written from the complete
 *    report, so no evidence is lost;
 *  - the clipboard text is trimmed to [BUDGET_BYTES], largest section first,
 *    keeping each trimmed section's TAIL (its newest lines - what a diagnosis
 *    reads), and every trimmed section starts with a visible marker naming the
 *    file that still holds everything;
 *  - the header, the leg meters and the read-park block are never trimmed.
 *
 * The budget is half the Binder limit on purpose: the parcel carries more than
 * the string (the ClipData label, the clip's own bookkeeping), so 512 KiB of
 * UTF-8 text leaves the transaction comfortably under it on every build. The
 * value is far above any report that is not pathological - a ~1.5 MB capture
 * comes from one unbounded section (the guide-match unmatched list), and the
 * cut lands there first by construction, since the largest section is picked.
 *
 * Kept free of Android imports for the same reason [DiagnosticsCapture] is: the
 * trimming arithmetic is the part worth testing, and it is testable only off a
 * device.
 */
internal object DiagnosticsClipboard {

    /**
     * UTF-8 bytes of clipboard text allowed per press. Half of the ~1 MB Binder
     * buffer, leaving room for the parcel's own overhead (see the type KDoc).
     */
    const val BUDGET_BYTES = 512 * 1024

    /** How much of the currently largest section one pass gives up. */
    private const val TRIM_DIVISOR = 4

    /**
     * The clipboard rendering of a report.
     *
     * [trimmed] is false only when the text is the whole report. [trimmedKb] is
     * what the status line prints, rounded UP so a copy that took 511.5 KiB
     * never reads as 511 when it is at the ceiling.
     */
    data class Clipped(
        val text: String,
        val bytes: Int,
        val trimmed: Boolean,
        val trimmedSections: List<String>
    ) {
        val trimmedKb: Int get() = (bytes + 1023) / 1024
    }

    /**
     * Renders [sections] for the clipboard, trimming until it fits [budgetBytes].
     *
     * Trailing newline kept: it is what the report text has always ended with,
     * and a paste of a report is easier to mark the end of with it.
     */
    fun clip(
        sections: List<DiagnosticsSection>,
        fileName: String?,
        budgetBytes: Int = BUDGET_BYTES
    ): Clipped {
        // Mutable working copies, plus a marker slot per section. The marker is
        // kept OUT of the line list so dropping the oldest lines can never drop
        // the marker itself.
        val lines = sections.map { section -> section.lines.toMutableList() }
        val markers = arrayOfNulls<String>(sections.size)

        fun markerFor(index: Int): String = marker(sections[index].name, fileName)

        fun sectionBytes(index: Int): Int {
            var bytes = markers[index]?.let { byteSize(it) + 1 } ?: 0
            lines[index].forEach { line -> bytes += byteSize(line) + 1 }
            return bytes
        }

        fun totalBytes(): Int = sections.indices.sumOf { index -> sectionBytes(index) }

        var total = totalBytes()
        if (total <= budgetBytes) {
            return Clipped(
                text = render(sections, lines, markers),
                bytes = total,
                trimmed = false,
                trimmedSections = emptyList()
            )
        }

        while (total > budgetBytes) {
            // Largest section first, exactly the ranking F0 measured: the
            // section doing the damage is the one that gives way.
            var pick = -1
            var pickBytes = -1
            for (index in sections.indices) {
                if (sections[index].protected) continue
                if (lines[index].isEmpty()) continue
                val size = sectionBytes(index)
                if (size > pickBytes) {
                    pickBytes = size
                    pick = index
                }
            }
            if (pick < 0) break

            val body = lines[pick]
            val drop = (body.size / TRIM_DIVISOR).coerceAtLeast(1)
            repeat(drop) { body.removeAt(0) }
            if (markers[pick] == null) markers[pick] = markerFor(pick)
            total = totalBytes()
        }

        val text = render(sections, lines, markers)
        return Clipped(
            text = text,
            bytes = byteSize(text),
            trimmed = markers.any { it != null },
            trimmedSections = sections.indices
                .filter { index -> markers[index] != null }
                .map { index -> sections[index].name }
        )
    }

    /** The complete report: every section, every line, in build order. */
    fun fullText(sections: List<DiagnosticsSection>): String =
        buildString {
            sections.forEach { section ->
                section.lines.forEach { line -> append(line).append('\n') }
            }
        }

    /**
     * The one-line marker a trimmed section starts with.
     *
     * The shape is `[<section> trimmed — full report in <file>]`: the
     * spec's `[… trimmed — full report in <file>]` with the section name
     * in the ellipsis's place, so the paste says WHICH block was cut as well as
     * where the whole thing still is. The em dash is the report's own
     * punctuation (see DiagnosticsCapture.failedStatus), so a paste keeps one
     * voice.
     */
    fun marker(name: String, fileName: String?): String {
        val where = fileName?.let { "full report in $it" } ?: "full report could not be saved"
        return "[$name trimmed \u2014 $where]"
    }

    fun byteSize(text: String): Int = text.toByteArray(StandardCharsets.UTF_8).size

    private fun render(
        sections: List<DiagnosticsSection>,
        lines: List<List<String>>,
        markers: Array<String?>
    ): String =
        buildString {
            sections.indices.forEach { index ->
                markers[index]?.let { marker -> append(marker).append('\n') }
                lines[index].forEach { line -> append(line).append('\n') }
            }
        }
}
