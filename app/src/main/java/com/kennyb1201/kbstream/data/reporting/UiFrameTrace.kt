package com.kennyb1201.kbstream.data.reporting

import android.os.Build
import android.os.SystemClock
import android.view.Choreographer

/**
 * Scrolling, measured.
 *
 * The app's only Choreographer until now measured the compositor's period for
 * the player's frame-rate match, and the only dropped-frame number anywhere was
 * Exo's session summary - so every scrolling report had to be argued from code
 * shape (scrolling dig five, part 1). This is the browsing half: while a surface
 * is scrolling, it times consecutive frames and keeps the last session's
 * histogram, per surface, in a shape COPY DIAGNOSTICS prints in one line.
 *
 * Scoped two ways, both deliberate:
 *
 *  - **Per surface.** A session belongs to the label that started it (`home`,
 *    `guide`, `library`, `catalog`), so a paste says WHICH screen stuttered. A
 *    session-global average cannot (the same defect dig four proved about the
 *    hero decode counter). A D-pad walk reports under `<label>-walk`: the walk
 *    across a rail and the scroll that got the viewer to it are different
 *    gestures, and one paste can carry both instead of the newer displacing the
 *    older.
 *  - **Per scroll session.** Sampling starts when scrolling starts and ends when
 *    it stops. Nothing is sampled while a screen sits still, so the instrument
 *    costs nothing at rest, and the number describes the gesture the viewer
 *    actually made rather than a whole app session's mix.
 *
 * The ring is small and LONGEST-WINS per label: one line per surface, and a
 * later session replaces it only when it measured at least as many frames. The
 * report is copied AFTER the gesture, by walking to Settings to copy it - so a
 * 7-frame stray step on that trip must not displace the 64-frame walk the report
 * is about. A tie keeps the newer line, because its numbers are as long and
 * fresher, so a second full walk still refreshes the sample. Everything here
 * must run on the main thread (Choreographer's own rule); Compose effects and
 * the diagnostics builder both do.
 */
object UiFrameTrace {

    /** Deltas kept per session: ~10 s of 60 Hz frames, a long fling. */
    private const val MAX_FRAMES = 600

    /**
     * The label a hold's frames are filed under when no other meter owns the
     * moment - see [noteGlideActive]. Same shape as a surface's line, so a paste
     * carries `frame: home-glide` beside `frame: home-walk`.
     */
    private const val GLIDE_LABEL = "home-glide"

    /** Surfaces remembered at once - one line each in the report. */
    private const val MAX_LABELS = 8

    /**
     * How long after a session closes its decodes still count as its own.
     *
     * Long enough to cover the hero's 600 ms art dwell and the tile warms queued
     * behind the 3-permit semaphore on a slow box, short enough that touching the
     * D-pad on the way to Settings cannot re-open a walk's accounting.
     */
    private const val WALK_TAIL_MS = 2_000L

    private class Session(
        val label: String,
        /**
         * The churn counters as they stood when the gesture opened.
         *
         * Only the DELTA is this gesture's: the counters are process-lifetime,
         * so a walk read after a fling would otherwise report every body that
         * ran since launch. Taken here rather than in the composable because the
         * session is what decides which frames belong to the gesture.
         */
        val churnAtStart: Map<String, Long>
    ) {
        val deltas = IntArray(MAX_FRAMES)
        var count = 0

        /**
         * The session's frames that had an image decode land inside them.
         *
         * The same deltas, filed twice: one population for the gesture, one for
         * the frames a bitmap was completed in. A frame is put here at most once
         * however many decodes landed in it, because the question is whether the
         * frame carried one, not how many (see [FrameHistogram.decodeSplit]).
         */
        val decodeDeltas = IntArray(MAX_FRAMES)
        var decodeCount = 0

        /**
         * The same frames filed by WHERE their time went (2026-11-21).
         *
         * Pushed by [noteFramePhases] from the platform's FrameMetrics, on the
         * frame thread like everything else here, so the three arrays share one
         * count and one index: they are the same frame, measured three ways.
         * See [FrameHistogram.phaseSplit] for what the three aggregates mean and
         * which fix each one points at, and [FrameHistogram.uiParts] for the split
         * of `ui` into animation, layout and draw.
         */
        val phaseUi = IntArray(MAX_FRAMES)
        val phaseRender = IntArray(MAX_FRAMES)
        val phaseTotal = IntArray(MAX_FRAMES)

        /**
         * `ui` split into the three things it is made of (2026-11-21, second
         * split). The first split answered "which thread"; the 0.9.431 walk
         * then showed `uiP50=107ms` with `renderP50=8ms`, and "composition,
         * layout or recordDisplayList" is still three different fixes. Filed
         * on the same index as the aggregates above, from the same frame.
         */
        val phaseAnim = IntArray(MAX_FRAMES)
        val phaseLayout = IntArray(MAX_FRAMES)
        val phaseDraw = IntArray(MAX_FRAMES)

        /**
         * The rest of the frame's TOTAL_DURATION (2026-12-04): `swap` is the
         * buffers being handed to the compositor and `delay` is the frame
         * waiting for its turn.
         *
         * Naming them became the next question the moment the first full split
         * arrived: the 0.9.647 paste read `uiP50=5ms renderP50=4ms` beside
         * `totalP50=32ms`, so twenty-three of every thirty-two milliseconds were
         * in neither of the two phases the app owns - and those two halves have
         * opposite fixes (a graphics cost we can cut, or a frame that finished
         * early and was paced). See [FrameHistogram.unaccountedSplit].
         */
        val phaseSwap = IntArray(MAX_FRAMES)
        val phaseDelay = IntArray(MAX_FRAMES)
        var phaseCount = 0

        /**
         * The same frames filed by the gesture that owned them (2026-12-04).
         *
         * `glide` is a HOLD - the row slides under a stationary highlight, so
         * the frame composes the tile scrolling in. `step` is a PRESS - the
         * highlight moves to the next card and the frame animates the card that
         * took focus. The two are different fixes, and nothing in the line so
         * far separates them: the 0.9.653 walk read `p50=16ms` beside
         * `p95=83ms` and `>33=111` of 456, and that line cannot say which half
         * owned the tail.
         *
         * The deltas are the [deltas] population, split, and the anim values are
         * the [phaseAnim] readings, split - so each half is a p50/p95 of the
         * frames the viewer was actually in, and `animP50` says whether that
         * half was paying for composition or only waiting for vsync.
         */
        val glideDeltas = IntArray(MAX_FRAMES)
        var glideCount = 0
        val stepDeltas = IntArray(MAX_FRAMES)
        var stepCount = 0
        val glideAnim = IntArray(MAX_FRAMES)
        var glideAnimCount = 0
        val stepAnim = IntArray(MAX_FRAMES)
        var stepAnimCount = 0

        /**
         * How many times the glide flag went ON in this session.
         *
         * The counter that tells `glide(none)` apart from a broken probe: a walk
         * that never held reads `ons=0`, and one whose holds were filed
         * elsewhere reads `ons=1` or more with no glide frames to show for it.
         * The 0.9.654 field walk printed `glide(none)` with no way to tell which
         * it was, which sent the next question to the wrong place.
         */
        var glideOns = 0

        var lastFrameNs = 0L
        var callback: Choreographer.FrameCallback? = null
    }

    private val entries = ArrayDeque<String>()

    /**
     * Frames measured by the line kept for each label: the longest-wins guard.
     *
     * A number beside [entries] rather than a parse of the rendered line - the
     * comparison must not depend on the text it renders.
     */
    private val keptFrames = HashMap<String, Int>()

    /**
     * Written on the main thread; also READ from loader threads, by
     * [ImageLoadTrace]'s caller asking whether a decode landed inside a metered
     * gesture. Volatile so that answer is not stale.
     */
    @Volatile
    private var active: Session? = null

    /**
     * `SystemClock.elapsedRealtime()` when the last session closed, 0 before any.
     *
     * The session closes 350 ms after the last step (ScrollFrameMeter's settle),
     * and the work that step asked for finishes later than that: the
     * hero's art dwell is 600 ms and the tile warms queue behind their semaphore.
     * [inWalkWindow] uses this so a count of "what the walk cost" still includes
     * those decodes instead of losing precisely the ones the walk asked for.
     */
    @Volatile
    private var lastEndedAtMs = 0L

    /**
     * Whether the Home rail is gliding RIGHT NOW (2026-12-04, the walk split).
     *
     * Written by HomeScreen from the same state its cards read through
     * `LocalGlideActive` - a CompositionLocal cannot be read from a Choreographer
     * callback, and the tag has to be the gesture that was running when the
     * frame was drawn, not the one running when the report was read.
     *
     * See [FrameHistogram.gestureSplit] for why the line needed the split.
     */
    @Volatile
    private var gliding = false

    /**
     * The label of the glide whose session [noteGlideActive] opened.
     *
     * Home is not the only glide any more (2026-12-05, the all-screens pass): the
     * Library's grid glides too, and a session filed under `home-glide` would
     * read as a Home frame line in a paste taken on the Library. One session runs
     * at a time, so the opening edge is the one that names it.
     */
    @Volatile
    private var glideLabel: String = GLIDE_LABEL

    /**
     * Publishes the Home rail's glide flag to the frame recorders, and meters the
     * glide itself.
     *
     * A glide moves no focus, so [com.kennyb1201.kbstream.ui.components.TrackFocusSteps]
     * - which opens its session on a STEP - has nothing to open one on: its settle
     * is [com.kennyb1201.kbstream.ui.components.WALK_SETTLE_MS] (350 ms) after the
     * step that preceded the hold, and the hold arms the glide later than that. So
     * the one gesture the split exists to measure was measured by nothing at all.
     * The 2026-12-04 five-second-hold paste showed it exactly: `glideHook on
     * V[ev=82 own=28 d=6 r=3 u=7 arm=2 st=5 nf=0]` beside `glide(none ons=0)` and
     * 17 frames - five glides that ran, and a sample that was the tail of the step
     * before them.
     *
     * So the rising edge opens a session of its own when nothing else is running,
     * under [GLIDE_LABEL], and the falling edge closes it. A glide that begins
     * inside a walk's session files into that session instead (its label is not
     * ours to end), which is the case the split was built for and the reason the
     * `ons` count stays.
     */
    fun noteGlideActive(on: Boolean, label: String = GLIDE_LABEL) {
        val was = gliding
        gliding = on
        // Rising edge only: a stop and a start inside one walk is two glides, a
        // repeated `true` is the same one re-announced.
        if (on && !was) {
            active?.let { if (it.glideOns < MAX_FRAMES) it.glideOns++ }
            if (active == null) {
                glideLabel = label
                begin(glideLabel)
            }
        } else if (!on && was) {
            endIf(glideLabel)
        }
    }

    /**
     * Starts (or restarts) the session for [label].
     *
     * One session at a time: two scrollables cannot be under one finger, and a
     * meter that opened a second session would have to decide which frames
     * belonged to which - the newest begin wins, and the one it displaced is
     * finished so its sample is not lost.
     */
    fun begin(label: String) {
        active?.let { finish(it) }
        val session = Session(label, ComposeChurn.snapshot())
        active = session
        // Robolectric advances its clock inline on every vsync, so a callback
        // that posts itself again every frame would loop forever inside one
        // idle(); under the test runtime keep the session record and lines but
        // skip the frame sampler.
        if (Build.FINGERPRINT?.equals("robolectric", ignoreCase = true) == true) return
        val choreographer = Choreographer.getInstance()
        val callback =
            object : Choreographer.FrameCallback {
                override fun doFrame(frameTimeNanos: Long) {
                    // A stale callback can land after its session was finished
                    // (removeFrameCallback is not retroactive): drop it.
                    if (active !== session) return
                    val previous = session.lastFrameNs
                    session.lastFrameNs = frameTimeNanos
                    if (previous != 0L && session.count < MAX_FRAMES) {
                        val deltaMs = ((frameTimeNanos - previous) / 1_000_000L).toInt()
                        if (deltaMs > 0) {
                            session.deltas[session.count++] = deltaMs
                            // The same frame, filed under the gesture that drew
                            // it (see the glide arrays in [Session]).
                            if (gliding) {
                                if (session.glideCount < MAX_FRAMES) {
                                    session.glideDeltas[session.glideCount++] = deltaMs
                                }
                            } else if (session.stepCount < MAX_FRAMES) {
                                session.stepDeltas[session.stepCount++] = deltaMs
                            }
                            // The same clock ImageLoadTrace stamps with, so this
                            // is not a comparison across two time bases.
                            val decodeEndNs = ImageLoadTrace.lastDecodeEndNanos()
                            if (decodeEndNs > previous && decodeEndNs <= frameTimeNanos &&
                                session.decodeCount < MAX_FRAMES
                            ) {
                                session.decodeDeltas[session.decodeCount++] = deltaMs
                            }
                        }
                    }
                    choreographer.postFrameCallback(this)
                }
            }
        session.callback = callback
        choreographer.postFrameCallback(callback)
    }

    /** Ends the running session, keeping its histogram if it was long enough. */
    fun end() {
        val session = active ?: return
        active = null
        finish(session)
    }

    /** Whether a session is running - the scroll surface's own question. */
    fun isRunning(): Boolean = active != null

    /**
     * One frame's time, split by the thread that spent it.
     *
     * The caller is FrameMetricsMeter, which is the only place that can read the
     * platform's per-frame breakdown. It passes three ints rather than the
     * FrameMetrics object so this file keeps its single Android dependency (the
     * Choreographer above) and the arithmetic stays in [FrameHistogram].
     *
     * Ignored when no session is open: the listener runs for every frame of the
     * window, including the thousands that are not a metered gesture, and a
     * session's sample has to be the gesture's own frames or the percentiles
     * describe the session rather than the walk.
     *
     * A frame with nothing at all to report is dropped, because a FrameMetrics
     * metric the platform does not have comes back as METRIC_UNKNOWN and would
     * otherwise be filed as a real 0 ms.
     */
    fun noteFramePhases(
        animMs: Int,
        layoutMs: Int,
        drawMs: Int,
        syncMs: Int,
        commandMs: Int,
        totalMs: Int,
        swapMs: Int = 0,
        delayMs: Int = 0
    ) {
        val session = active ?: return
        val uiMs = (animMs + layoutMs + drawMs).coerceAtLeast(0)
        val renderMs = (syncMs + commandMs).coerceAtLeast(0)
        if (uiMs <= 0 && renderMs <= 0 && totalMs <= 0 && swapMs <= 0 && delayMs <= 0) return
        if (session.phaseCount >= MAX_FRAMES) return
        val at = session.phaseCount
        session.phaseUi[at] = uiMs
        session.phaseRender[at] = renderMs
        session.phaseTotal[at] = totalMs.coerceAtLeast(0)
        session.phaseAnim[at] = animMs.coerceAtLeast(0)
        session.phaseLayout[at] = layoutMs.coerceAtLeast(0)
        session.phaseDraw[at] = drawMs.coerceAtLeast(0)
        session.phaseSwap[at] = swapMs.coerceAtLeast(0)
        session.phaseDelay[at] = delayMs.coerceAtLeast(0)
        session.phaseCount++
        // The same frame's `anim` reading, filed by gesture: whether a slow
        // frame is composition or pacing is a per-half question.
        val animMsAtLeastZero = animMs.coerceAtLeast(0)
        if (gliding) {
            if (session.glideAnimCount < MAX_FRAMES) {
                session.glideAnim[session.glideAnimCount++] = animMsAtLeastZero
            }
        } else if (session.stepAnimCount < MAX_FRAMES) {
            session.stepAnim[session.stepAnimCount++] = animMsAtLeastZero
        }
    }

    /**
     * Whether a metered gesture is open, or closed within [WALK_TAIL_MS].
     *
     * The image trace's question, not the scroll surface's: a decode belongs to
     * the walk if it lands while the walk is open OR in the short tail after it,
     * because the art a step asks for is decoded after the last step - the hero's
     * dwell alone is 600 ms against a 350 ms settle. Gating on [isRunning] alone
     * drops exactly those decodes (build-387 note, [ImageLoadTrace]).
     */
    fun inWalkWindow(): Boolean {
        val since = lastEndedAtMs
        return active != null ||
            (since != 0L && SystemClock.elapsedRealtime() - since <= WALK_TAIL_MS)
    }

    /** Whether the running session (if any) is [label]'s. */
    fun isRunning(label: String): Boolean = active?.label == label

    /**
     * Ends the running session only if it is [label]'s.
     *
     * A COMPOSABLE'S OWN session ends on its own gesture's stop signal, so it
     * must not close another surface's - see [
     * com.kennyb1201.kbstream.ui.components.TrackFocusSteps], whose settle timer
     * fires after its last step and could otherwise end a scroll that started in
     * the meantime.
     */
    fun endIf(label: String) {
        if (active?.label != label) return
        end()
    }

    /** One line per surface that has scrolled this session; empty before that. */
    fun lines(): List<String> = synchronized(entries) { entries.toList() }

    private fun finish(session: Session) {
        session.callback?.let { callback ->
            runCatching { Choreographer.getInstance().removeFrameCallback(callback) }
        }
        session.callback = null
        // Before the length check: even a session too short to print still marks
        // the moment a gesture ended, which is what the tail is measured from.
        lastEndedAtMs = SystemClock.elapsedRealtime()
        val stats = FrameHistogram.of(session.deltas, session.count) ?: return
        // The composables this gesture actually executed, counted in their own
        // bodies (see [ComposeChurn]). A suffix, not a second line: it is read
        // against this line's `frames=` and `animP50=`, and a separate entry
        // could be displaced by the ring without them.
        val churn = ComposeChurn.suffix(ComposeChurn.since(session.churnAtStart))
        val line = FrameHistogram.line(session.label, stats) +
            // The verdict before the splits: a paste can be read for pass/fail
            // without doing the arithmetic by hand (see [FrameBudget]).
            FrameBudget.suffix(stats) +
            FrameHistogram.decodeSplit(
                FrameHistogram.of(session.decodeDeltas, session.decodeCount),
                decodeFrames = session.decodeCount,
                sessionFrames = stats.frames
            ) +
            FrameHistogram.phaseSplit(
                ui = FrameHistogram.phases(session.phaseUi, session.phaseCount),
                render = FrameHistogram.phases(session.phaseRender, session.phaseCount),
                total = FrameHistogram.phases(session.phaseTotal, session.phaseCount),
                phaseFrames = session.phaseCount,
                sessionFrames = stats.frames
            ) +
            FrameHistogram.uiParts(
                anim = FrameHistogram.phases(session.phaseAnim, session.phaseCount),
                layout = FrameHistogram.phases(session.phaseLayout, session.phaseCount),
                draw = FrameHistogram.phases(session.phaseDraw, session.phaseCount),
                phaseFrames = session.phaseCount,
                sessionFrames = stats.frames
            ) +
            FrameHistogram.unaccountedSplit(
                swap = FrameHistogram.phases(session.phaseSwap, session.phaseCount),
                delay = FrameHistogram.phases(session.phaseDelay, session.phaseCount),
                phaseFrames = session.phaseCount,
                sessionFrames = stats.frames
            ) +
            FrameHistogram.gestureSplit(
                glide = FrameHistogram.of(session.glideDeltas, session.glideCount),
                step = FrameHistogram.of(session.stepDeltas, session.stepCount),
                glideAnim = FrameHistogram.phases(session.glideAnim, session.glideAnimCount),
                stepAnim = FrameHistogram.phases(session.stepAnim, session.stepAnimCount),
                glideOns = session.glideOns
            ) +
            churn
        synchronized(entries) {
            // Longest wins for a label. The report is read after the gesture, on
            // the way to Settings, so a short stray session taken on that trip
            // must not displace the walk the paste is about; a tie keeps the
            // newer numbers (FrameHistogram.supersedes).
            if (!FrameHistogram.supersedes(stats.frames, keptFrames[session.label])) return
            keptFrames[session.label] = stats.frames
            // The prefix finds the label's SLOT to refresh in place. The count
            // above came from the map, never from parsing a rendered line.
            val slot = entries.indexOfFirst { it.startsWith("frame: ${session.label} ") }
            if (slot >= 0) {
                entries[slot] = line
            } else {
                entries.addLast(line)
                while (entries.size > MAX_LABELS) {
                    val dropped = entries.removeFirst()
                    // A label that fell out of the ring loses its count with it,
                    // or a number nothing displays would still veto a shorter
                    // line that is now the only one there is.
                    keptFrames.keys.toList().forEach { label ->
                        if (dropped.startsWith("frame: $label ")) keptFrames.remove(label)
                    }
                }
            }
        }
    }
}
