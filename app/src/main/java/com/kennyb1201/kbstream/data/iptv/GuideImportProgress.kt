package com.kennyb1201.kbstream.data.iptv

import com.kennyb1201.kbstream.data.format.DateFormats
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * How an import ENDED - the class a finished pass reports, because "back to
 * zero" is not an outcome.
 *
 * The field report behind this: every refresh and every manual press ended as a
 * silent return to "0 programs" whether the guide had been re-downloaded, the
 * server had answered `304 Not Modified` (and been honored for a guide with no
 * programs at all), or the download had failed. These three are the answers the
 * viewer and the support capture actually need.
 */
sealed interface GuideImportOutcome {
    /**
     * A body was parsed and promoted; [programs] is what the guide now holds.
     *
     * [resumed] says this attempt continued a stopped one (its staged rows were
     * kept and the document's first rows skipped) rather than starting over. It
     * is what lets the pass's verdict line say `resumed`, which is the field
     * test's whole question: did the retry pick the import up, or begin it
     * again.
     */
    data class Imported(val programs: Int, val resumed: Boolean = false) : GuideImportOutcome

    /**
     * The server said `304 Not Modified` and the stored guide could satisfy it.
     *
     * [channels] and [programsInWindow] are the counts that satisfied it - the
     * evidence that "unchanged" is the right answer rather than a stale
     * validator hiding an empty guide.
     */
    data class Unchanged(
        val channels: Int,
        val programsInWindow: Int
    ) : GuideImportOutcome

    /** Nothing landed; [message] names the class (an HTTP code when there is one). */
    data class Failed(val message: String) : GuideImportOutcome

    /**
     * The feed answered with a body that held NO programs, and the live guide
     * had some, so the import was refused and the existing guide kept (see the
     * empty-feed guard in [XmltvImporter]).
     *
     * Deliberately an outcome and not a [Failed]: nothing went wrong on this
     * device, the provider's guide is empty. Saying so is the whole point - the
     * field case this comes from read as a silent two-second no-op at "0
     * programs" through three rounds of triage, while the app had quietly kept
     * (or, before this guard, discarded) the guide underneath.
     */
    data object EmptyFeedKeptLive : GuideImportOutcome

    /**
     * The viewer stopped the pass with the setup screen's Cancel action.
     *
     * A third class beside Imported/Unchanged and Failed on purpose. Nothing
     * went wrong, so it must not read as a failure the viewer has to act on; and
     * the pass DID end, so it must not read as a silent return to zero either.
     * `[XmltvImporter]` only promotes a source on a complete parse, so a
     * cancelled pass leaves the guide exactly as it was - which is what this
     * says.
     */
    data object Cancelled : GuideImportOutcome
}

/**
 * Whether this outcome actually LANDED a guide - the one rule the freshness
 * markers are allowed to follow.
 *
 * Both import paths used to stamp on anything that did not throw: a `304`, an
 * empty feed kept live and a zero-program promote all counted as "imported", so
 * the marker said fresh for a guide that had not changed (or had just been
 * emptied) and every automatic retry stayed suppressed for the full 12h
 * cadence. That is how a blank guide stayed blank until someone pressed
 * IMPORT EPG by hand.
 *
 * Landed means the stored guide can be read: a promoted parse that kept
 * programs, or a `304` honored over a guide that already holds programs in the
 * read window (the same bar as `honorNotModified`). Everything else - a
 * refused empty feed, a zero-program promote, a `304` answered over an empty
 * guide, a timeout, a failure, a cancelled pass - is an ANSWER but not a new
 * guide, so it must leave the markers alone and let the cadence retry.
 */
internal val GuideImportOutcome.landed: Boolean
    get() = when (this) {
        is GuideImportOutcome.Imported -> programs > 0
        is GuideImportOutcome.Unchanged -> programsInWindow > 0
        is GuideImportOutcome.EmptyFeedKeptLive,
        is GuideImportOutcome.Failed,
        is GuideImportOutcome.Cancelled -> false
    }

/**
 * The phase of a guide import, as far as anyone outside it can tell.
 *
 * Only two, because they are the two a viewer can tell apart: the long
 * streaming parse, and the single re-key that promotes what was parsed into
 * the live guide. The swap is one `@Transaction` and reports nothing from
 * inside, so it is exactly the stretch that needs saying out loud — on a
 * several-hundred-megabyte guide it runs for a minute or more with the UI
 * otherwise silent.
 */
enum class GuideImportPhase { READING, SAVING }

/**
 * What the guide import is doing right now.
 *
 * [bytesRead] and [rowsParsed] are for the source being read, so they restart
 * (legitimately) when a multi-source import moves to the next guide. The
 * elapsed clock is [startedAtMs], the whole pass, so it never restarts.
 */
data class GuideImportState(
    val sourceIndex: Int = 1,
    val sourceCount: Int = 1,
    val bytesRead: Long = 0L,
    val rowsParsed: Int = 0,
    val phase: GuideImportPhase = GuideImportPhase.READING,
    val startedAtMs: Long = 0L,
    /**
     * Null while the pass is running; set on the terminal state published by
     * [GuideImportProgress.finish] so the status line can state what happened.
     */
    val outcome: GuideImportOutcome? = null,
    /**
     * Which pass this state belongs to (see [GuideImportProgress.begin]).
     *
     * Zero for a state that was never opened through [GuideImportProgress.begin]
     * - every state a pass publishes has one, and it is what keeps a STOPPED
     * pass's final write from blanking the status of a newer one that is already
     * running.
     */
    val passId: Long = 0L,
    /**
     * The newest program end the LIVE guide held when the pass finished.
     *
     * Carried on the terminal state - not recomputed by the screen - because it
     * is a fact about the import's own moment: a feed that is frozen shows up
     * as a date in the past, next to the outcome that just told the viewer
     * nothing landed. Null when the guide has never held a program (nothing to
     * say) and while a pass is running.
     */
    val guideEndsAtMs: Long? = null,
    /**
     * True while a replacement press is waiting (bounded) for the cancelled
     * previous pass to unwind. The status line names this instead of sitting
     * at "0.0 MB · 0 programs" looking wedged itself.
     */
    val replacingStuckImport: Boolean = false
)

/**
 * Live progress for the guide (EPG) import, so "IMPORTING…" can say what it is
 * importing and how far it has got.
 *
 * The report came from a field TV: the user pressed IMPORT EPG, the button read
 * "IMPORTING..." for five minutes and there was no way to tell a slow import
 * from a stuck one. Nothing in the app could tell them either — the importer
 * logs `IMPORT START` / `IMPORT PROGRESS` / `IMPORT END elapsedMs=...` to
 * logcat, where no viewer will ever see it. A guide from a live provider is
 * routinely a few hundred megabytes across hundreds of thousands of
 * `<programme>` entries, parsed and inserted on a TV whose storage is slow and
 * whose heap is small, so "several minutes" is normal — and an import that IS
 * wedged (a stalled socket, a download that has silently restarted) looks
 * exactly the same from the outside.
 *
 * So the numbers the importer already computes are published here instead of
 * only logged, and the setup screen shows them. This object holds state, not
 * policy: when a pass is not open every write is a no-op, which keeps the
 * background worker's imports from publishing a phantom pass nobody asked for.
 */
object GuideImportProgress {

    private val _state = MutableStateFlow<GuideImportState?>(null)

    /** Null when no import is running; the status line then shows nothing. */
    val state: StateFlow<GuideImportState?> = _state.asStateFlow()

    /**
     * Whether a pass is OPEN right now - the one fact every surface reads.
     *
     * The setup screen, the guide screen and the ViewModel's own button state
     * all have to agree about "is an import running", and they used to be fed by
     * different things: the ViewModel kept a boolean of its own while the
     * numbers came from here, so a screen could show "IMPORTING…" next to no
     * progress at all (the field report from a TV guest: a whole six-source pass
     * read as a bare "EPG importing" line, with no source number, megabytes or
     * clock, on the one screen the viewer could not leave). Reading the pass
     * itself is what makes the disagreement impossible: a pass is open exactly
     * while this object holds a state it has not closed, so "running" and "has
     * numbers" are the same question.
     */
    val isRunning: Boolean
        get() = _state.value?.let { it.outcome == null } ?: false

    /** Source of [GuideImportState.passId]; only [begin] reads it. */
    private val passCounter = java.util.concurrent.atomic.AtomicLong(0L)

    private val _waiting = MutableStateFlow<Set<String>>(emptySet())

    /**
     * The sources currently BLOCKED on the import mutex, by source URL.
     *
     * Imports serialize on one process-wide mutex, but this object's counters
     * belong to whichever import is READING. A queued source therefore
     * publishes nothing while it waits, which its own stall watchdog read as a
     * wedge - it aborted at three minutes, retried onto the same mutex, and
     * surfaced EpgStalledException for a healthy provider.
     *
     * Per SOURCE, not a count: a watchdog may only pause for its OWN queueing.
     * A count pauses the reader's watchdog too whenever a second source is
     * queued, which would hide a genuinely wedged download behind the import
     * that is waiting for it. See [com.kennyb1201.kbstream.data.iptv.EpgImportWatchdog].
     */
    val waiting: StateFlow<Set<String>> = _waiting.asStateFlow()

    fun beginWaiting(sourceUrl: String) {
        val key = sourceUrl.trim()
        if (key.isEmpty()) return
        _waiting.value = _waiting.value + key
    }

    fun endWaiting(sourceUrl: String) {
        val key = sourceUrl.trim()
        if (key.isEmpty()) return
        _waiting.value = _waiting.value - key
    }

    /**
     * Opens a pass over [sourceCount] guide sources, returning its id.
     *
     * The id is the pass's own handle on the shared status line: [finish] takes
     * it back, so a pass that is stopped (by Cancel, by the button's restart, by
     * a profile switch) can only ever write about itself.
     */
    fun begin(
        sourceCount: Int,
        startedAtMs: Long = System.currentTimeMillis()
    ): Long {
        val passId = passCounter.incrementAndGet()
        _state.value = GuideImportState(
            sourceIndex = 1,
            sourceCount = sourceCount.coerceAtLeast(1),
            startedAtMs = startedAtMs,
            passId = passId
        )
        return passId
    }

    /**
     * Moves to source [sourceIndex] (1-based). Bytes and rows count from zero
     * again: they describe the guide being read, not the pass.
     */
    fun startSource(sourceIndex: Int) {
        update { state ->
            state.copy(
                sourceIndex = sourceIndex.coerceAtLeast(1),
                bytesRead = 0L,
                rowsParsed = 0,
                phase = GuideImportPhase.READING,
                replacingStuckImport = false
            )
        }
    }

    /** Marks the open pass as replacing a cancelled stuck pass during its bounded join. */
    fun replacingStuckImport() {
        update { state -> state.copy(replacingStuckImport = true) }
    }

    fun bytes(total: Long) {
        update { state -> state.copy(bytesRead = total.coerceAtLeast(0L)) }
    }

    fun rows(parsed: Int) {
        update { state -> state.copy(rowsParsed = parsed.coerceAtLeast(0)) }
    }

    fun phase(phase: GuideImportPhase) {
        update { state -> state.copy(phase = phase) }
    }

    /**
     * Closes the pass [passId], reporting [outcome] when the caller has one.
     *
     * With no outcome this CLEARS the line, which is what the background worker
     * wants (it publishes nothing at all). A pass the viewer started reports its
     * class instead: a download that completed must not read as a silent return
     * to zero, and a `304` the store could satisfy must say so - it is the
     * outcome most easily mistaken for "nothing happened".
     *
     * A pass only ever closes ITSELF. A stopped pass reaches this from its own
     * `finally`, after a newer pass may already have opened the line - and the
     * unconditional write it used to do blanked that newer pass's progress, the
     * shape that left a running import reading as a bare "importing" with
     * nothing behind it. A pass that has already reported an outcome (the Cancel
     * action reports one on the viewer's behalf) cannot report a second one
     * either, so cancelling and then letting the coroutine unwind keeps the
     * cancelled state on screen instead of wiping it.
     *
     * [passId] of 0 means "no handle": the write applies unconditionally, which
     * is what tests and the terminal-state assertions use.
     *
     * [guideEndsAtMs] is the live guide's newest program end, published so a
     * frozen feed reads as one (see [label]).
     */
    fun finish(
        passId: Long = 0L,
        outcome: GuideImportOutcome? = null,
        guideEndsAtMs: Long? = null
    ) {
        if (passId != 0L) {
            val current = _state.value ?: return
            if (current.passId != passId) return
            if (current.outcome != null) return
        }
        _state.value = outcome?.let {
            GuideImportState(outcome = it, guideEndsAtMs = guideEndsAtMs, passId = passId)
        }
    }

    private fun update(block: (GuideImportState) -> GuideImportState) {
        _state.value = _state.value?.let(block)
    }

    /**
     * The status line: what is being imported and how far along it is, e.g.
     *
     *     source 2/3 · 34.2 MB · 128,400 programs · 4:12
     *     saving 128,400 programs · 4:40
     *
     * Empty when no pass is open. [nowMs] is a parameter so the elapsed half is
     * testable; the screen passes the clock.
     *
     * The wording is the viewer's, not the parser's: "program" here, "No program
     * data" on the guide screen. Only the source this reads spells the word the
     * XMLTV way, as `<programme>`.
     */
    fun label(
        state: GuideImportState?,
        nowMs: Long,
        use24Hour: Boolean
    ): String {
        if (state == null) return ""
        val text = state.outcome?.let { outcomeLabel(it) } ?: buildList {
            if (state.replacingStuckImport) {
                add(IptvText.importReplacingStuck())
            }
            if (state.sourceCount > 1) {
                add(IptvText.importSourceProgress(state.sourceIndex, state.sourceCount))
            }
            if (state.phase == GuideImportPhase.SAVING) {
                add(IptvText.importSavingPrograms(grouped(state.rowsParsed)))
            } else {
                add(IptvText.importMegabytes(megabytes(state.bytesRead)))
                add(IptvText.importPrograms(grouped(state.rowsParsed)))
            }
            add(elapsed(state.startedAtMs, nowMs))
        }.joinToString(" · ")
        return withStaleness(text, state.guideEndsAtMs, nowMs, use24Hour)
    }

    /**
     * The staleness fact appended to a finished pass: when the newest program
     * the live guide holds ENDED in the past, the guide is frozen, and that is
     * the one sentence that would have closed the field case immediately (the
     * guide read "No program data" on every channel while the provider, TiviMate
     * on the same feed and the app all agreed the file was there).
     *
     * Only ever past: a guide that runs to next Thursday says nothing here, and
     * neither does a source that has never held a program.
     */
    internal fun withStaleness(
        text: String,
        guideEndsAtMs: Long?,
        nowMs: Long,
        use24Hour: Boolean
    ): String {
        if (guideEndsAtMs == null || guideEndsAtMs <= 0L || guideEndsAtMs >= nowMs) return text
        val ended = DateFormats.time(guideEndsAtMs, DateFormats.monthDayClock(use24Hour))
        return IptvText.importDataEnded(text, ended)
    }

    /**
     * The finished pass in the viewer's words.
     *
     * "programs", not "programmes": the guide screen says "No program data" and
     * the button says IMPORT EPG, so the status line says programs too. Only the
     * importer's own log spells it the XMLTV way.
     */
    internal fun outcomeLabel(outcome: GuideImportOutcome): String = when (outcome) {
        is GuideImportOutcome.Imported ->
            IptvText.importOutcomeImported(grouped(outcome.programs))

        is GuideImportOutcome.Unchanged ->
            IptvText.importOutcomeUnchanged(
                grouped(outcome.channels),
                grouped(outcome.programsInWindow)
            )

        is GuideImportOutcome.EmptyFeedKeptLive ->
            IptvText.importOutcomeEmptyFeed()

        is GuideImportOutcome.Cancelled ->
            IptvText.importOutcomeCancelled()

        is GuideImportOutcome.Failed -> outcome.message
    }

    /** One decimal place, so 0.4 MB is visibly moving while a guide arrives. */
    private fun megabytes(bytes: Long): String =
        String.format(Locale.US, "%.1f", bytes.coerceAtLeast(0L) / 1_048_576.0)

    private fun grouped(count: Int): String =
        String.format(Locale.US, "%,d", count.coerceAtLeast(0))

    /** `m:ss`, or `h:mm:ss` once an import runs past the hour. */
    private fun elapsed(startedAtMs: Long, nowMs: Long): String {
        if (startedAtMs <= 0L) return "0:00"
        val totalSeconds = ((nowMs - startedAtMs) / 1_000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3_600L
        val minutes = (totalSeconds % 3_600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }
}
