package com.kennyb1201.kbstream.data.reporting

/**
 * The guide grid's geometry, in the paste (spec 2026-12-11, F5).
 *
 * A guide report that describes a press - the columns that fit, the two title
 * lines, the walk's frames - is not comparable across builds unless the paste
 * also says which geometry drew it: the same screen at 6dp a minute and at 8 is
 * a different guide. One line, once per process, naming the scale the cells
 * were laid out at.
 *
 * Process-wide and first-wins on purpose: the ring it prints into is sixteen
 * lines and a viewer can open the guide many times, so a per-open line would
 * push the entry and focus evidence out of the ring it exists to keep. A
 * restart re-notes, which is the point - a changed constant is what a new build
 * is.
 */
object GuideGeometryTrace {

    @Volatile
    private var noted = false

    /** Notes [line] once per process. */
    fun note(line: () -> String) {
        if (noted) return
        noted = true
        GuideTrace.note(line())
    }

    /** Test hook: the next note prints. */
    fun reset() {
        noted = false
    }
}
