package com.kennyb1201.kbstream.ui.iptv

import com.kennyb1201.kbstream.data.format.DateFormats
import com.kennyb1201.kbstream.data.iptv.IptvChannelWithEpg
import com.kennyb1201.kbstream.data.iptv.IptvPlaylist
import com.kennyb1201.kbstream.data.iptv.IptvText
import com.kennyb1201.kbstream.data.iptv.XmltvProgram
import java.util.Calendar
import java.util.Locale

/**
 * The pure half of the TV guide: what a program card SAYS.
 *
 * The audit finding this answers is that `GuideScreen.kt` — 3,200 lines, the
 * one screen in the app with no test at all — kept its text rules inside
 * composables, where nothing could reach them. "3 hr 20 min left", "in <1 min",
 * "Today · 9:05pm–10:00pm" and the setup panel's diagnostic line are all
 * decisions, not layout, and every one of them has an edge case that a viewer
 * sees as a bug: a program that already ended, a start time under a minute
 * away, a window that began yesterday.
 *
 * They are `internal`, not `private`, so `GuideRulesTest` can call them
 * directly — the same split the home rail's rules use (`LocalNextUpRules.kt`),
 * and the reason this file has no Compose import: nothing here needs one.
 */

/**
 * Time left in the program now on air, or null when there is none to show.
 *
 * Rounds UP to the next whole minute, so the last 30 seconds of a program read
 * "1 min left" rather than "0 min left" — a zero would look like a bug and a
 * negative would be nonsense. Null (rather than "0 min left") is the signal to
 * render no badge at all.
 */
internal fun formatRemainingLabel(msUntilEnd: Long): String? {
    if (msUntilEnd <= 0L) return null
    val totalMinutes = ((msUntilEnd + 59_999L) / 60_000L).toInt()
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours > 0 && minutes > 0 -> "$hours hr $minutes min left"
        hours > 0 -> "$hours hr left"
        else -> "$minutes min left"
    }
}

/**
 * How long until the next program starts, as the guide's "Up next" caption.
 *
 * The unit changes with the distance — minutes, then hours, then days — and
 * anything under a minute collapses to "in <1 min" instead of "in 0 min".
 * A start time that has already passed reads "starting": the schedule is
 * refreshed on a 30s tick, so a program whose start just went by is genuinely
 * starting, not late.
 */
internal fun formatStartsInLabel(msUntilStart: Long): String =
    when {
        msUntilStart <= 0L -> "starting"
        msUntilStart < 60_000L -> "in <1 min"
        msUntilStart < 3_600_000L -> "in ${msUntilStart / 60_000L} min"
        msUntilStart < 86_400_000L -> "in ${msUntilStart / 3_600_000L} hr"
        else -> "in ${msUntilStart / 86_400_000L} d"
    }

/**
 * `9:05 AM - 10:00 AM` or `09:05 - 10:00`, in the device's own zone.
 *
 * [use24Hour] is the viewer's clock setting (settings -> Interface), and it is
 * required rather than defaulted: this label appears on every cell of the guide,
 * so a call site that forgot the flag would be a guide that disagrees with the
 * clock in its own header.
 */
internal fun formatTimeRange(startMillis: Long, endMillis: Long, use24Hour: Boolean): String {
    val fmt = if (use24Hour) DateFormats.CLOCK_24H else DateFormats.CLOCK_12H
    return "${DateFormats.time(startMillis, fmt)} - ${DateFormats.time(endMillis, fmt)}"
}

/**
 * The catch-up dialog's window caption: `Today · 9:05pm–10:00pm`.
 *
 * The day is relative to *the current day*, not to the window, which is why
 * this one takes an explicit `nowMillis`: a caption that depends on the wall
 * clock cannot be tested, and this is exactly the label that says "Yesterday"
 * when it should say "Today" if the day boundary is computed wrongly. Callers
 * leave it at the default.
 *
 * The three-way split is today / yesterday / weekday, and it replaced a
 * yesterday / today / weekday split that could not label the past correctly.
 * The old order tested `start < midnight` first and answered "Yesterday" for
 * EVERY earlier day, so the weekday branch only ever ran for a start in the
 * future and a three-day-old catch-up programme - catch-up reaches back a week
 * - was captioned "Yesterday". Writing this file's test is what surfaced it:
 * the caption is shown in a dialog nobody diffs.
 *
 * The en dash and the middle dot are deliberate (`\u2013`, `\u00b7`) — the file
 * is ASCII and these are the characters the rest of the UI uses.
 */
internal fun formatCatchupWindow(
    startUtcMillis: Long,
    endUtcMillis: Long,
    nowMillis: Long = System.currentTimeMillis(),
    /**
     * The viewer's clock. Defaulted to the 12-hour shape the caption has always
     * had, because this is a dialog label rather than the guide's grid: both
     * call sites pass the setting explicitly, and a test that does not care
     * should not have to state it.
     */
    use24Hour: Boolean = false,
    todayLabel: String = "Today",
    yesterdayLabel: String = "Yesterday"
): String {
    fun fmt(millis: Long): String {
        val cal = Calendar.getInstance()
        cal.timeInMillis = millis
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)
        // 24-hour keeps the leading zero ("09:05"), because a window caption
        // reads as a range and "9:05-10:00" makes the two halves look like
        // different formats.
        if (use24Hour) return String.format(Locale.US, "%02d:%02d", hour, minute)
        val h12 = if (hour % 12 == 0) 12 else hour % 12
        return String.format(
            Locale.US,
            "%d:%02d%s",
            h12,
            minute,
            if (hour >= 12) "pm" else "am"
        )
    }

    val now = Calendar.getInstance()
    now.timeInMillis = nowMillis
    val dayStart = now.clone() as Calendar
    dayStart.set(Calendar.HOUR_OF_DAY, 0)
    dayStart.set(Calendar.MINUTE, 0)
    dayStart.set(Calendar.SECOND, 0)
    dayStart.set(Calendar.MILLISECOND, 0)
    val today = dayStart.timeInMillis
    // A calendar day is not always 24 hours: on the two DST-change days it is
    // 23 or 25, so adding a day's worth of milliseconds to today's midnight
    // walks into the wrong day.
    // A window that began at 23:30 on a fall-back evening read as a weekday
    // name instead of "Today", and one that began at 00:30 on the following
    // morning read as "Today". Both days are found instead by flooring the
    // start to its own midnight, which is the same day the viewer's clock shows.
    val yesterday = (dayStart.clone() as Calendar).apply {
        add(Calendar.DAY_OF_MONTH, -1)
    }.timeInMillis
    val startDay = (dayStart.clone() as Calendar).apply {
        timeInMillis = startUtcMillis
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    // Today, then yesterday, then the weekday name for anything older - and
    // for anything in the future, which is what this branch did before the
    // past was handled properly.
    val dayLabel: String = when (startDay) {
        today -> todayLabel
        yesterday -> yesterdayLabel
        else -> DateFormats.time(startUtcMillis, DateFormats.WEEKDAY)
    }
    return "$dayLabel \u00b7 ${fmt(startUtcMillis)}\u2013${fmt(endUtcMillis)}"
}

/**
 * The setup panel's single diagnostic line, e.g.
 * `Playlist ready  •  EPG provided  •  Extra EPG x2  •  Channels 412`.
 *
 * Only facts that are actually known are listed: a channel count with no
 * playlist loaded, or a name that is blank, would be noise. The extra-EPG
 * count splits on both newline and semicolon because that field is the user's
 * own paste of several URLs and they arrive in either shape.
 */
/**
 * The guide's request bookkeeping: which channel ids are waiting on an answer.
 *
 * Split out of [IptvViewModel] because the rule here is the difference between
 * a row that finishes loading and one that reads "Loading guide..." for the
 * rest of the session, and the guide's flow cannot be rendered in a unit test
 * (there is no Compose test infrastructure), so this is the seam the behaviour
 * is pinned at.
 *
 * The flow cancels an in-flight lineup query the moment a newer batch arrives
 * (`flatMapLatest`), and a superseded query never emits - so its channels are
 * never merged. The queue therefore has to hold un-answered ids ACROSS that
 * cancellation instead of keeping only the newest batch.
 */
internal object GuideRequestQueue {

    /**
     * Add a freshly visible batch to what is already outstanding. Addition,
     * not replacement: a batch whose query a later batch cancels is still
     * waiting and must ride the next request rather than being dropped.
     */
    fun enqueue(pending: Set<String>, requested: Set<String>): Set<String> =
        pending + requested

    /**
     * Drop only the ids the latest emission actually answered, leaving
     * anything still outstanding in the queue so the next request carries it.
     * Sweeping the queue empty here is what stranded every superseded batch.
     */
    fun clearAnswered(pending: Set<String>, resolved: Set<String>): Set<String> =
        pending - resolved
}

/**
 * The guide clock: moving the rows the guide has already loaded forward with the
 * wall clock, without asking the database.
 *
 * The guide keeps NOW/NEXT current on a two-minute tick, and that tick used to
 * re-issue the whole loaded batch - a lineup query for up to 80 channels x 960
 * programs, every two minutes, for as long as the guide was open. It was the
 * single heaviest thing the app repeated, and almost all of it was wasted: the
 * programs were already in memory, and the clock moving only changes WHICH of
 * them is "on now".
 *
 * What is in memory is enough to answer any moment up to the end of the loaded
 * list. Past that the database is genuinely needed - and that point is a
 * schedule boundary, not a two-minute grid, so a tick that can be answered in
 * memory asks for nothing at all.
 *
 * Pure, so [GuideRulesTest] can pin the boundary cases (a program ending between
 * two ticks, a listing that has run out, a row that never had one) without a
 * Compose test harness, which this module does not carry.
 */
internal object GuideClockAdvance {

    /** What one clock tick does to the rows already loaded. */
    internal data class Step(
        /** Rows the clock has moved, keyed by playlist channel id. */
        val advanced: Map<String, IptvChannelWithEpg>,
        /** Rows whose loaded programs have run out: only a query can move them. */
        val expiredIds: Set<String>,
    )

    /**
     * Every program a loaded row still holds, in schedule order.
     *
     * A row carries the program on air, the one after it, and the "coming up"
     * strip - which together are every program the last query returned for that
     * channel (see `IptvRepository.mapChannels`), so nothing is invented here.
     */
    private fun loadedPrograms(item: IptvChannelWithEpg): List<XmltvProgram> =
        buildList(2 + item.upcoming.size) {
            item.now?.let(::add)
            item.next?.let(::add)
            addAll(item.upcoming)
        }.sortedBy { it.startUtcMillis }

    /**
     * True when [item] can still say what is on now or next at [nowUtcMillis].
     *
     * False is the one state a tick cannot fix: the newest program the row
     * holds started before the clock reached it, so the schedule has run out.
     * A row that never had a program at all is false too - "no program data" is
     * a settled answer rather than a stale one, and re-asking would be the
     * churn this exists to remove.
     */
    fun canAnswer(item: IptvChannelWithEpg, nowUtcMillis: Long): Boolean =
        loadedPrograms(item).any { it.startUtcMillis >= nowUtcMillis }

    /**
     * [item] re-read at [nowUtcMillis]. Programs that have finished are dropped,
     * the one on air becomes NOW, and the first one still ahead becomes NEXT.
     *
     * Copied rather than mutated so an unchanged row compares equal to itself
     * and a tick that moved nothing (the common case: a tick inside a program,
     * which is every tick but one per program) can be left out of the state
     * entirely instead of forcing a recomposition.
     */
    private fun advancePrograms(
        item: IptvChannelWithEpg,
        programs: List<XmltvProgram>,
        nowUtcMillis: Long,
    ): IptvChannelWithEpg {
        val now = programs.firstOrNull {
            nowUtcMillis >= it.startUtcMillis && nowUtcMillis < it.endUtcMillis
        }
        // STRICTLY ahead, not "at or after". A program whose start is exactly
        // nowUtcMillis is the one on air (the predicate above claimed it), so
        // `>=` here made it NEXT as well and drew one program on both cards.
        // The clock lands on a program boundary often enough for this to be a
        // real, if narrow, state. IptvRepository.mapChannels holds the same
        // rule; the two must not drift.
        val next = programs.firstOrNull { it.startUtcMillis > nowUtcMillis }
        return item.copy(
            now = now,
            next = next,
            upcoming = if (next == null) {
                emptyList()
            } else {
                programs.filter { it.startUtcMillis > next.startUtcMillis }
            },
        )
    }

    /**
     * One tick over every row the guide has loaded.
     *
     * A row whose loaded programs have run out is BOTH advanced (so it keeps
     * saying what is on air instead of claiming a program that ended an hour ago
     * is still running) and reported as expired, which is the caller's cue to
     * re-query it - the re-query either restores the rest of its schedule or
     * confirms there is none, exactly as one batch of the old full re-query did,
     * but for the handful of channels that needed it rather than all of them.
     */
    fun step(
        loaded: Map<String, IptvChannelWithEpg>,
        nowUtcMillis: Long,
    ): Step {
        if (loaded.isEmpty()) return Step(emptyMap(), emptySet())

        val advanced = LinkedHashMap<String, IptvChannelWithEpg>()
        val expired = LinkedHashSet<String>()

        loaded.forEach { (channelId, item) ->
            val programs = loadedPrograms(item)
            // A row with no programs at all is left alone: an unmatched channel
            // has nothing to advance, and re-querying it on every tick is the
            // cost this path removes. A new import or playlist bump re-requests
            // the window for it anyway.
            if (programs.isEmpty()) return@forEach

            val moved = advancePrograms(item, programs, nowUtcMillis)
            if (moved != item) advanced[channelId] = moved
            if (programs.none { it.startUtcMillis >= nowUtcMillis }) expired += channelId
        }

        return Step(advanced, expired)
    }
}

/**
 * State produced when a group chip gains focus.
 */
internal data class ChipFocusState(
    val selectedGroup: String,
    val moveFocusToChannelList: Boolean,
)

/**
 * LazyColumn key for one program search hit.
 *
 * Channel + start alone is NOT unique: a playlist with two EPG sources for one
 * channel (or an overlapping entry) holds two programmes at the same channel
 * and start, and a duplicate LazyColumn key throws
 * `IllegalArgumentException("Key ... was already used")` and takes the whole
 * screen down - Sentry ANDROID-S, from the guide's PROGRAM search results. The
 * end time separates the common overlap; [index] is the guaranteed tiebreaker
 * for an exact duplicate. Pure so [GuideRulesTest] can pin the uniqueness
 * instead of only the device.
 */
internal fun guideProgramHitKey(
    channelId: String,
    startUtcMillis: Long,
    endUtcMillis: Long,
    index: Int,
): String = "program|$channelId|$startUtcMillis|$endUtcMillis|$index"

/**
 * What pressing a program-search hit does.
 *
 * The rows show a PROGRAM - its title, its channel, its time - so the press has
 * to deliver that program. It used to tune the channel whatever the time was,
 * which is right only while the hit is airing: for the "what's on tonight"
 * search the guide exists for, it opened a different program with nothing on
 * screen saying so.
 */
internal enum class ProgramHitPress {
    /** Airing now: the press tunes the channel, which is showing it. */
    WATCH_LIVE,

    /** Still ahead: the press arms a reminder for this program. */
    SET_REMINDER,

    /** Ahead, already reminded: the press takes the reminder back off. */
    CANCEL_REMINDER,

    /**
     * Already over: there is nothing to watch and nothing to remind, so the
     * press keeps its one useful meaning and tunes the channel live. The row
     * says so rather than implying the program itself is about to appear.
     */
    WATCH_LIVE_ENDED
}

/**
 * The press [startUtcMillis]..[endUtcMillis] deserves at [nowUtcMillis].
 *
 * A reminder is only a toggle while the program is still AHEAD: once it has
 * started the reminder has either fired or missed, and the channel is what the
 * viewer can act on. Pure, so both screens (TV and phone) read one rule and
 * [GuideRulesTest] can pin the three cases.
 */
internal fun programHitPress(
    startUtcMillis: Long,
    endUtcMillis: Long,
    nowUtcMillis: Long,
    reminderSet: Boolean
): ProgramHitPress = when {
    startUtcMillis > nowUtcMillis && reminderSet -> ProgramHitPress.CANCEL_REMINDER
    startUtcMillis > nowUtcMillis -> ProgramHitPress.SET_REMINDER
    nowUtcMillis < endUtcMillis -> ProgramHitPress.WATCH_LIVE
    else -> ProgramHitPress.WATCH_LIVE_ENDED
}

/**
 * The line under a program hit that names what its press will do.
 *
 * The row already carries the title and the time range; this is the half that
 * was missing - a promise about the press itself.
 */
internal fun programHitActionLabel(press: ProgramHitPress): String = when (press) {
    ProgramHitPress.WATCH_LIVE -> "On now · press to watch"
    ProgramHitPress.SET_REMINDER -> "Press to set a reminder"
    ProgramHitPress.CANCEL_REMINDER -> "Reminder set · press to cancel"
    ProgramHitPress.WATCH_LIVE_ENDED -> "Ended · press to watch live"
}

/**
 * The group selection a chip's focus event must produce.
 *
 * Focus always wins: `selectedGroup` follows the focused chip, and a focus
 * event cancels any pending move-to-list transit that was waiting a frame to
 * pull focus into the list. The old `if (!moveFocusToChannelList)` guard
 * swallowed the update when Left/Right landed in that transit window, leaving
 * the focused chip and `selectedGroup` diverged: the chips row sat scrolled to
 * the focused chip while the selected group's chip was off-screen, and the
 * channel list's Up path could not reach it. Because a focus event also clears
 * the flag, the transit is cancelled by the same update.
 *
 * Pure so [GuideRulesTest] can pin the divergence fix without a Compose test
 * harness, which this module does not carry.
 */
internal fun chipFocusState(
    focusedGroup: String,
    moveFocusToChannelList: Boolean,
): ChipFocusState = ChipFocusState(
    selectedGroup = focusedGroup,
    moveFocusToChannelList = false,
)

/**
 * Whether a group chip may take focus right now.
 *
 * A Left/Right on the channel list (or Down on a chip) starts a move-to-list
 * transit, and that transit swaps every keyed row of the list, so focus is
 * cleared for a frame before the re-anchor lands. The chips are the nearest
 * focusables and default resolution used to drop focus back onto the first one;
 * its focus handler then adopted that chip's group and cancelled the transit
 * flag, so the walk reset to "All" after a press or two. Refusing focus for the
 * duration of the transit leaves the re-anchor as the only thing that runs, and
 * the chips are reachable again the moment it settles -- the deliberate Up-from
 * -list path sets a different flag and is never blocked by this.
 *
 * Pure so [GuideRulesTest] can pin the rule without a Compose test harness,
 * which this module does not carry.
 */
internal fun chipRowAcceptsFocus(listTransitPending: Boolean): Boolean =
    !listTransitPending

/**
 * Which row inherits the selection when the selected row is removed from the
 * channel list.
 *
 * Hiding a channel takes its row out of the list being browsed, and the guide
 * used to answer that by resetting to the list's FIRST channel - scrolling the
 * whole list back to the top - while Compose's focus followed the removed row
 * out of the composition and landed up on the group chips row. The row the
 * viewer had just acted on was thrown away twice over.
 *
 * [removedAt] - the removed row's index in the list as it was - is the answer:
 * whichever row now occupies that slot is the one the viewer's eyes are
 * already on. A removal at the END of the list hands the selection to the row
 * before it (the anchor clamps into the new bounds), and an anchor that cannot
 * be placed (-1: a selection that was never in the previous list) starts at the
 * top. Null means there is no list left to inherit anything.
 *
 * Pure, so [GuideRulesTest] can pin the vicinity rule without a Compose test
 * harness, which this module does not carry.
 */
internal fun inheritedChannelRowIndex(removedAt: Int, newSize: Int): Int? {
    if (newSize <= 0) return null
    return removedAt.coerceIn(0, newSize - 1)
}

internal fun buildSetupDiagnosticsText(
    playlistUrl: String,
    epgUrl: String,
    playlistName: String,
    playlist: IptvPlaylist?,
    channelCount: Int,
    isImportingGuide: Boolean,
    guideImportLabel: String,
    extraEpgUrls: String = ""
): String {
    return buildList {
        add(if (playlistUrl.isBlank()) IptvText.diagPlaylistMissing() else IptvText.diagPlaylistReady())
        add(if (epgUrl.isBlank()) IptvText.diagEpgOptional() else IptvText.diagEpgProvided())
        val extraEpgCount = extraEpgUrls.split('\n', ';').count { it.isNotBlank() }
        if (extraEpgCount > 0) add(IptvText.diagExtraEpg(extraEpgCount))
        if (playlist != null) add(IptvText.diagChannels(channelCount))
        if (guideImportLabel.isNotBlank()) {
            add(IptvText.diagEpgImporting(guideImportLabel))
        } else if (isImportingGuide) {
            // Never a bare "EPG importing". An open pass always has a label now
            // (see GuideImportProgress.isRunning: "running" and "has numbers" are
            // the same question), so this branch is only the instant between a
            // pass opening and its first byte - and even then it says where the
            // pass is instead of only that one exists, which is what left the
            // field reading "EPG importing" at a screen with nothing behind it.
            add(IptvText.diagEpgStarting())
        }
        if (playlistName.isNotBlank()) add(IptvText.diagName(playlistName))
    }.joinToString("  \u2022  ")
}

/**
 * How long after the search field's editing session ends a Back is still read as
 * the keyboard's rather than the viewer's.
 *
 * Fire OS's leanback keyboard is a window of its own and hands the app a Back
 * as well as closing itself, so one press ate both the keyboard and the results
 * the viewer was about to read (on Google TV the leanback IME swallows Back,
 * which is why the same press there only closed the keyboard). A Back that
 * lands within this window of the session ending is that echo, not the viewer.
 * Long enough to cover the IME's close, short enough that a considered second
 * press is never mistaken for it.
 */
internal const val SEARCH_IME_ECHO_MS = 700L

/**
 * Whether a Back press belongs to the search field's keyboard rather than to the
 * results the viewer is reading.
 *
 * True while the field is still editing, and true for a moment after it stops.
 * Both halves are needed because the keyboard's close and the field's own state
 * can arrive in EITHER order on Fire TV: a Back that beats the session's end is
 * caught by [editing], and one that trails it by a frame or two is caught by the
 * echo window. Only a Back with the keyboard genuinely gone - and not just gone -
 * closes the search, so the press the viewer makes to shut the keyboard can no
 * longer take the results with it.
 *
 * Pure, so [GuideRulesTest] can pin both orders without a Compose test harness,
 * which this module does not carry.
 */
internal fun searchBackClosesKeyboard(
    editing: Boolean,
    sinceEditingChangeMs: Long,
    echoMs: Long = SEARCH_IME_ECHO_MS
): Boolean = editing || sinceEditingChangeMs in 0 until echoMs

/**
 * How long after the app's window regains focus a Back is still read as the
 * keyboard's.
 *
 * The Back belongs to the same physical press that closed the keyboard, so it
 * arrives within a frame or two of the refocus. A considered second press is
 * seconds away, never sub-second - which is why this is wider than
 * [SEARCH_IME_ECHO_MS] and still cannot swallow one.
 */
internal const val SEARCH_REFOCUS_ECHO_MS = 1000L

/**
 * Whether a Back belongs to the Fire TV keyboard rather than the search dialog:
 * the app's window just got focus back after losing it while the search was up,
 * and the Back lands inside the echo. The keyboard is a window the app cannot
 * see (no IME insets for it), so the refocus is the only observable trace of
 * its close - the field's editing state may have ended long before (Done,
 * blur) while the keyboard stayed up.
 *
 * [searchBackClosesKeyboard] stays the first arm and is unchanged; this only
 * adds the case it cannot cover. A lost stamp of zero means "never lost", and a
 * refocus stamped before the loss (a clock that moved back) is not an echo
 * either.
 */
internal fun searchBackBelongsToKeyboard(
    editing: Boolean,
    sinceEditingChangeMs: Long,
    windowLostAt: Long,
    windowRefocusedAt: Long,
    echoMs: Long = SEARCH_IME_ECHO_MS,
    refocusEchoMs: Long = SEARCH_REFOCUS_ECHO_MS,
    nowMs: Long = System.currentTimeMillis()
): Boolean =
    searchBackClosesKeyboard(editing, sinceEditingChangeMs, echoMs) ||
        (
            windowLostAt != 0L && windowRefocusedAt - windowLostAt >= 0 &&
                nowMs - windowRefocusedAt in 0 until refocusEchoMs
            )

/**
 * What one Back press does while the guide's search overlay is up.
 *
 * [searchBackBelongsToKeyboard] answers WHOSE press it was. This answers what
 * following that answer must DO, and the two keyboard outcomes are not the same
 * thing: a press that lands while the IME is still connected only closed the
 * IME, while a press that lands after it has gone ends the field's session.
 *
 * Collapsing the two - ending the session on every keyboard press - is what
 * left the search bar read-only with a live keyboard still attached (Fire
 * Stick, 2026-11-27): Fire OS closes its keyboard AND hands the app the press,
 * the session ended while the IME was still connected, and the box read blank
 * with every letter landing nowhere until ENTER re-armed it.
 */
internal enum class SearchBackAction {
    /** The press was the IME's and the IME is still connected: change nothing. */
    KeepKeyboardSession,

    /** The press was the IME's and the IME is gone: end the session, keep the query. */
    EndKeyboardSession,

    /** The viewer's press: close the overlay and clear the query. */
    CloseSearch
}

/**
 * What to do with a Back that reached the guide while the search overlay is up.
 *
 * [keyboardWindowUp] is the caller's read of "another window - on Fire TV the
 * system keyboard - is in front of the overlay right now", i.e. the overlay's
 * own window has held the focus and lost it. It is deliberately NOT the echo
 * windows: those say a keyboard closed a moment ago, never that one is still
 * open. Only this says the IME is still connected.
 *
 * Pure, so [GuideRulesTest] can pin every order the three signals can arrive in
 * without a Compose harness.
 */
internal fun searchBackAction(
    editing: Boolean,
    sinceEditingChangeMs: Long,
    windowLostAt: Long,
    windowRefocusedAt: Long,
    keyboardWindowUp: Boolean,
    nowMs: Long = System.currentTimeMillis(),
    echoMs: Long = SEARCH_IME_ECHO_MS,
    refocusEchoMs: Long = SEARCH_REFOCUS_ECHO_MS
): SearchBackAction = when {
    // A keyboard is still IN FRONT of the overlay: this press only closed it.
    // The session must survive, or the field goes read-only underneath a live
    // IME - the blank bar that typing could not reach.
    keyboardWindowUp -> SearchBackAction.KeepKeyboardSession
    // The keyboard is gone but its trace is still warm: the press was its own
    // (either order Fire OS delivers the close and the press in), so end the
    // session and keep the query and the results.
    searchBackBelongsToKeyboard(
        editing = editing,
        sinceEditingChangeMs = sinceEditingChangeMs,
        windowLostAt = windowLostAt,
        windowRefocusedAt = windowRefocusedAt,
        echoMs = echoMs,
        refocusEchoMs = refocusEchoMs,
        nowMs = nowMs
    ) -> SearchBackAction.EndKeyboardSession
    else -> SearchBackAction.CloseSearch
}
