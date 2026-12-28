package com.kennyb1201.kbstream.ui.player

import java.io.File
import kotlin.math.roundToInt

/**
 * Pure preparation for an ASS/SSA sidecar: deciding whether a file is one,
 * repairing the header sections libass insists on, listing the fonts to
 * attach, and choosing the size libass lays out against.
 *
 * Kept free of Android and JNI types on purpose. Everything that can be
 * wrong in this feature without a device to test on is a text or geometry
 * decision, and those are the parts covered by AssSubtitleSourceTest.
 */
internal object AssSubtitleSource {

    /** Extensions libass can be handed directly. */
    private val ASS_EXTENSIONS = setOf("ass", "ssa")

    /** Font containers Android and fontconfig both understand. */
    private val FONT_EXTENSIONS = setOf("ttf", "otf", "ttc", "otc")

    /**
     * libass refuses a script with no `[Script Info]` section, and a sidecar
     * stripped down by a download service or a converter often is one. The
     * minimum libass needs before it will parse events at all.
     */
    private const val DEFAULT_SCRIPT_TYPE = "ScriptType: v4.00+"

    /**
     * The default style, so a file whose styling block was dropped still
     * renders as plain readable subtitles instead of nothing. Colours are
     * ASS's `&HAABBGGRR`: opaque white on a translucent black outline.
     */
    private val DEFAULT_STYLES = listOf(
        "[V4+ Styles]",
        "Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, " +
            "OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, " +
            "ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, " +
            "Alignment, MarginL, MarginR, MarginV, Encoding",
        "Style: Default,Arial,48,&H00FFFFFF,&H000000FF,&H00000000,&H80000000," +
            "0,0,0,0,100,100,0,0,1,2,0,2,10,10,10,1"
    )

    /**
     * Column order for an `[Events]` section that lost its `Format:` line.
     * This is the v4+ order, which is what every `.ass` in the wild uses; a
     * file that has `Dialogue:` lines but no format line has no order at all,
     * so the standard one is the only sane insertion.
     */
    private const val EVENTS_FORMAT =
        "Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text"

    /**
     * True when [text] looks like an ASS/SSA script rather than an SRT or a
     * WebVTT file. Sidecars are frequently served from URLs with no useful
     * extension (an OpenSubtitles download is a numeric file id), so the
     * decision cannot be made from the URI alone.
     */
    fun isAssContent(text: String): Boolean {
        if (text.isBlank()) return false
        val probe = text.lineSequence().take(PROBE_LINES).map { it.trim() }
        return probe.any { line ->
            line.equals("[Script Info]", ignoreCase = true) ||
                line.equals("[V4+ Styles]", ignoreCase = true) ||
                line.equals("[V4 Styles]", ignoreCase = true) ||
                (line.startsWith("Dialogue:", ignoreCase = true) && ASS_TIME.containsMatchIn(line))
        }
    }

    /**
     * True when a file's own name says it is an ASS/SSA sidecar. The
     * content sniff in [isAssContent] is the authority; this only avoids
     * sniffing a file the name already settled.
     */
    fun isAssFileName(name: String?): Boolean =
        name?.substringAfterLast('.', "")?.lowercase() in ASS_EXTENSIONS

    /**
     * Returns a script libass can load: BOM stripped, line endings
     * normalised, and whichever of `[Script Info]`, `[V4+ Styles]` and
     * `[Events]` the file is missing filled in with sane defaults.
     *
     * A file that is already complete comes back as the caller's own string:
     * rebuilding it would only produce a second copy of it, and this runs on
     * every attach. Only a file that needs a repair is rebuilt.
     */
    /**
     * Applies the viewer's size/position controls to an ASS script's Style
     * lines (Batch I1). Exo no longer scales the finished overlay frame, so
     * authored \\pos/an placements and top signs stay where the script put
     * them; only the style's font size and bottom margin move. Both engines
     * answer the same settings through their own ASS style path.
     */
    fun applyViewerStyle(raw: String, sizeIndex: Int, positionIndex: Int): String {
        if (raw.isEmpty()) return raw
        val playResY = Regex("(?im)^PlayResY:\\s*(\\d+)").find(raw)
            ?.groupValues?.getOrNull(1)?.toFloatOrNull()?.takeIf { it > 0f } ?: 288f
        val fontScale = SubtitleOverlayStyle.scaleForSize(sizeIndex)
        val lift = -SubtitleOverlayStyle.liftDpForPosition(positionIndex) /
            360f * playResY
        var formatColumns: List<String>? = null
        val out = StringBuilder(raw.length + 64)
        raw.lineSequence().forEach { line ->
            val trimmed = line.trimStart()
            if (trimmed.startsWith("Format:", ignoreCase = true)) {
                formatColumns = trimmed.substringAfter(':')
                    .split(',').map { it.trim().lowercase() }
                out.append(line).append('\n')
                return@forEach
            }
            if (trimmed.startsWith("Style:", ignoreCase = true)) {
                val parts = trimmed.substringAfter(':').split(',').toMutableList()
                val columns = formatColumns ?: V4_PLUS_STYLE_COLUMNS
                val fontAt = columns.indexOf("fontsize")
                val marginAt = columns.indexOf("marginv")
                val alignAt = columns.indexOf("alignment")
                val alignment = if (alignAt in parts.indices) {
                    parts[alignAt].trim().toIntOrNull() ?: 2
                } else {
                    2
                }
                // Top-aligned signs keep their authored edge (nit 7/8/9);
                // moving their margin would push them toward centre.
                val topAnchored = alignment == 7 || alignment == 8 || alignment == 9
                if (fontAt in parts.indices) {
                    val old = parts[fontAt].trim().toFloatOrNull()
                    if (old != null) parts[fontAt] = (old * fontScale).formatStyleNumber()
                }
                if (marginAt in parts.indices && lift != 0f && !topAnchored) {
                    val old = parts[marginAt].trim().toFloatOrNull() ?: 0f
                    parts[marginAt] = (old + lift).coerceAtLeast(0f).formatStyleNumber()
                }
                out.append("Style:").append(parts.joinToString(",")).append('\n')
                return@forEach
            }
            out.append(line).append('\n')
        }
        return out.toString()
    }

    private fun Float.formatStyleNumber(): String =
        if (this == toInt().toFloat()) toInt().toString() else String.format(java.util.Locale.US, "%.2f", this)

    private val V4_PLUS_STYLE_COLUMNS = listOf(
        "name", "fontname", "fontsize", "primarycolour", "secondarycolour",
        "outlinecolour", "backcolour", "bold", "italic", "underline", "strikeout",
        "scalex", "scaley", "spacing", "angle", "borderstyle", "outline", "shadow",
        "alignment", "marginl", "marginr", "marginv", "encoding"
    )

    fun normalize(raw: String): String {
        if (raw.isEmpty()) return raw
        val text = raw.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        val lines = text.split('\n').toMutableList()

        val info = sectionRange(lines, SCRIPT_INFO)
        val styles = sectionRange(lines, "[V4+ Styles]")
            ?: sectionRange(lines, "[V4 Styles]")
        val events = sectionRange(lines, EVENTS_SECTION)

        // Nothing to repair: every section libass insists on is present, every
        // entry this function would insert is already there, and the line
        // endings, BOM and trailing newline are already what the rebuild below
        // would produce. The result would be byte-identical to the input, so
        // hand back the caller's own string instead of building a second copy
        // of it. A sidecar runs to a few hundred KB and its caller is holding
        // at least one other copy already.
        if (text == raw &&
            raw.endsWith("\n") &&
            !raw.endsWith("\n\n") &&
            info != null && hasEntry(lines, info, "ScriptType:") &&
            styles != null &&
            events != null && hasEntry(lines, events, "Format:")
        ) {
            return raw
        }

        if (info == null) {
            lines.add(0, DEFAULT_SCRIPT_TYPE)
            lines.add(0, SCRIPT_INFO)
        }
        val repairedInfo = sectionRange(lines, SCRIPT_INFO)
        if (repairedInfo != null && !hasEntry(lines, repairedInfo, "ScriptType:")) {
            lines.add(repairedInfo.first + 1, DEFAULT_SCRIPT_TYPE)
        }

        if (styles == null) {
            lines += DEFAULT_STYLES
        }

        val repairedEvents = sectionRange(lines, EVENTS_SECTION)
        when {
            repairedEvents == null -> lines += listOf(EVENTS_SECTION, EVENTS_FORMAT)
            !hasEntry(lines, repairedEvents, "Format:") ->
                lines.add(repairedEvents.first + 1, EVENTS_FORMAT)
        }

        return lines.joinToString("\n").trimEnd('\n') + "\n"
    }

    /**
     * How many `Dialogue:` events [raw] carries.
     *
     * A header-only script - a stylesheet with no events, which an addon's
     * subtitle offer can turn out to be - loads into libass perfectly happily and
     * then never draws a pixel. While it is loaded the overlay counts as live, so
     * the whole episode's real cues used to be swallowed for it. Counting the
     * events on the same normalised text the renderer parses is what lets the
     * attach path refuse such a script and leave the track to the flattened cues
     * the pipeline already renders. `Comment:` lines are not events: libass does
     * not draw them either.
     */
    fun dialogueEventCount(raw: String): Int = eventSummary(raw).count

    /**
     * Both facts the attach path needs, from ONE normalisation and one walk.
     *
     * [dialogueEventCount] and [eventBoundariesMs] are still separate for the
     * callers and tests that want one, but attaching used to call both and parse
     * the whole script twice on the main thread (perf audit, players #5).
     */
    data class EventSummary(val count: Int, val boundaries: LongArray)

    fun eventSummary(raw: String): EventSummary {
        if (raw.isBlank()) return EventSummary(0, LongArray(0))
        var count = 0
        val times = ArrayList<Long>()
        // Counted wherever they appear, not inside `[Events]`: a stripped file
        // can carry its Dialogue lines with the section header missing, and the
        // repair only adds an empty one. Nothing else in a script starts with
        // the keyword once the line is trimmed - a commented-out event starts
        // with `;`.
        normalize(raw).lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (!trimmed.startsWith(DIALOGUE_PREFIX, ignoreCase = true)) return@forEach
            count++
            // Start and End are the first two timestamps a `Dialogue:` line
            // carries. Read by shape rather than by splitting on commas: SSA
            // permits a decimal comma in a time, which a split would tear in
            // half (and the Text field may carry a time of its own, which is why
            // only the first two are taken).
            ASS_TIME.findAll(trimmed).take(2).forEach { match ->
                assTimeToMs(match.value)?.let(times::add)
            }
        }
        return EventSummary(count, times.toLongArray().apply { sort() })
    }

    /**
     * Every moment this script's picture can change: each `Dialogue:` line's
     * start and end, in milliseconds, ascending.
     *
     * libass can only say whether a frame CHANGED after rendering it, and the
     * render is the whole cost (a full-viewport native pass into the reused
     * bitmap). Scrolling dig five measured that shape: while playing, the overlay
     * re-rendered at 33 ms when something moved and 100 ms while the line was
     * static - ten full-viewport renders a second for a line that cannot change.
     *
     * These boundaries are the moments it CAN: the tick holds past a static
     * stretch and wakes at the next one (see the player's `assStaticHoldMs`). They
     * are parsed once per script on attach, never per frame.
     *
     * Text animation (`\t`, `\fad`, `\move`, karaoke) is not modelled here, and
     * does not need to be: an animating cue makes libass report a change on every
     * render, so the tick never reaches its static branch while one is playing.
     */
    fun eventBoundariesMs(raw: String): LongArray {
        return eventSummary(raw).boundaries
    }

    /** `0:00:05.00` / `0:00:05,00` to milliseconds, or null when it is not a time. */
    private fun assTimeToMs(text: String): Long? {
        val match = ASS_TIME.find(text.trim()) ?: return null
        val parts = match.value.replace(',', '.').split(':')
        if (parts.size != 3) return null
        val hours = parts[0].toLongOrNull() ?: return null
        val minutes = parts[1].toLongOrNull() ?: return null
        val seconds = parts[2].toDoubleOrNull() ?: return null
        return ((hours * 3600 + minutes * 60 + seconds) * 1000).toLong()
    }

    /**
     * Font files directly inside [dirs], in name order, capped at [limit].
     *
     * Only the top level is read: the directories that matter here (the
     * app's own drop-in folder, and the ones a user points at) are flat, and
     * a recursive walk of a system font tree would read tens of megabytes
     * into memory for fonts fontconfig can already reach.
     *
     * These are attached to libass by hand because fontconfig cannot see
     * them - it only knows the directories its config names, and an app's
     * private storage is not one of them.
     */
    fun collectFonts(dirs: List<File>, limit: Int = 32): List<File> =
        dirs.asSequence()
            .filter { it.isDirectory }
            .flatMap { dir -> dir.listFiles().orEmpty().asSequence() }
            .filter { it.isFile && it.extension.lowercase() in FONT_EXTENSIONS }
            .sortedBy { it.name }
            .take(limit)
            .toList()

    /**
     * The rectangle libass lays out against, given the video's own size.
     *
     * ASS positions are fractions of this rectangle, so it has to carry the
     * video's aspect ratio or every sign ends up misplaced - but rendering a
     * 4K frame of nothing but text costs real time on a TV box, so the long
     * edge is capped and the view scales the result back up.
     */
    fun viewport(
        videoWidth: Int,
        videoHeight: Int,
        maxWidth: Int = DEFAULT_MAX_WIDTH,
        maxHeight: Int = DEFAULT_MAX_HEIGHT
    ): IntArray {
        if (videoWidth <= 0 || videoHeight <= 0) {
            return intArrayOf(maxWidth, maxHeight)
        }
        val scale = minOf(
            1.0,
            maxWidth.toDouble() / videoWidth,
            maxHeight.toDouble() / videoHeight
        )
        val width = (videoWidth * scale).roundToInt().coerceAtLeast(1)
        val height = (videoHeight * scale).roundToInt().coerceAtLeast(1)
        return intArrayOf(width, height)
    }

    private const val SCRIPT_INFO = "[Script Info]"
    private const val EVENTS_SECTION = "[Events]"
    private const val DIALOGUE_PREFIX = "Dialogue:"
    private const val DEFAULT_MAX_WIDTH = 1920
    private const val DEFAULT_MAX_HEIGHT = 1080

    /** How far into a file to look before concluding it is not an ASS script. */
    private const val PROBE_LINES = 200

    /** `0:00:01.23`, the second-based timestamp a `Dialogue:` line carries. */
    private val ASS_TIME = Regex("""\d+:\d{2}:\d{2}[.,]\d+""")

    /**
     * The `start..end` line range of a `[Section]` body, or null when the
     * section header is absent. [IntRange.last] is the last line before the
     * next header (or the end of the file).
     */
    private fun sectionRange(lines: List<String>, header: String): IntRange? {
        val start = lines.indexOfFirst { it.trim().equals(header, ignoreCase = true) }
        if (start < 0) return null
        var last = lines.size - 1
        for (i in start + 1 until lines.size) {
            val trimmed = lines[i].trim()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                last = i - 1
                break
            }
        }
        // An empty body is `start until start`, which rangeOf cannot express.
        if (last < start + 1) last = start
        return start..last
    }

    /** Whether the section body carries an entry starting with [prefix]. */
    private fun hasEntry(lines: List<String>, section: IntRange, prefix: String): Boolean =
        lines.subList(section.first + 1, section.last + 1)
            .any { it.trim().startsWith(prefix, ignoreCase = true) }
}
