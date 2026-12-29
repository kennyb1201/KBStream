package com.kennyb1201.kbstream.ui.home

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.addon.MetaPreview
import com.kennyb1201.kbstream.data.bingecat.BingeCatRepository
import com.kennyb1201.kbstream.data.library.LibraryHomeRailItems
import com.kennyb1201.kbstream.data.library.LibraryHomeRailPin
import com.kennyb1201.kbstream.data.library.LibraryHomeRails
import com.kennyb1201.kbstream.data.library.LibraryItem
import com.kennyb1201.kbstream.data.library.LibrarySource
import com.kennyb1201.kbstream.data.library.key
import com.kennyb1201.kbstream.data.library.PinnedRailFeed
import com.kennyb1201.kbstream.data.library.PinnedRailHoldCard
import com.kennyb1201.kbstream.data.library.PinnedHoldScope
import com.kennyb1201.kbstream.data.library.PinnedRailHoldStore
import com.kennyb1201.kbstream.data.reporting.PinnedRailTrace
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * One Library list the viewer pinned to Home, with its rows already fetched.
 *
 * [held] means these rows are the last GOOD answer (spec 2026-12-10, F3): the
 * read this load did not come back, was empty or was filtered to nothing, so the
 * rail draws what it last drew instead of going blank. [outcome] is the word the
 * diagnostics report prints, so a paste can name which of those it was.
 */
data class LibraryHomeRailUi(
    val pin: LibraryHomeRailPin,
    val items: List<MetaPreview>,
    val held: Boolean = false,
    val outcome: String = PinnedRailTrace.OUTCOME_LOADED,
    val heldAgeMs: Long = 0L,
    val reason: String? = null
)

/**
 * What the pinned-rail loader produced: EVERY pin and its state, the rails Home
 * draws, and the pins Home has to explain or hide.
 *
 * The state carries every pin, not only the ones that loaded, because the merge
 * has to place a rail the viewer arranged even while it loads or holds, and
 * because "why is this rail not here" has four different answers (hidden, held,
 * empty, unreadable) that only the loader can tell apart.
 */
internal data class LibraryHomeRailsState(
    val pins: List<LibraryHomeRailPin> = emptyList(),
    val rails: List<LibraryHomeRailUi> = emptyList(),
    /** Pins whose list could not be READ and that have nothing held to draw. */
    val unreadable: List<String> = emptyList(),
    /** Pins the arrangement hides (they were not loaded at all). */
    val hidden: List<LibraryHomeRailPin> = emptyList(),
    /** One outcome per pin key, for the diagnostics block. */
    val outcomes: Map<String, PinnedRailTrace.PinOutcome> = emptyMap(),
    /**
     * True only after this load has settled: every visible pin answered or
     * failed. Held-first paint and in-flight reloads stay false, so Home never
     * warns while lists are still loading (Batch A1).
     */
    val settled: Boolean = false
)

/** How many pinned lists may be read at once. */
private const val RAIL_FANOUT = 3

/**
 * The pinned Library lists, loaded off the main thread.
 *
 * Re-runs when anything a rail depends on changes (spec F4): the pins, the
 * arrangement's hidden set, BingeCat's readiness and mapping, and
 * [PinnedRailFeed]'s counter - which the snapshot, the stored list-rows walk and
 * a session/mapping change all bump. Nothing polls.
 *
 * A held rail (F3) is published before the network is asked, so a cold start
 * paints the last good rows instead of a gap; the fresh rows replace it when
 * they land. A read that fails, is empty, or filters to nothing keeps the held
 * rail drawn and records why.
 */
@Composable
internal fun rememberLibraryHomeRails(): State<List<LibraryHomeRailUi>> {
    val state = rememberLibraryHomeRailsState()
    return remember(state) { derivedStateOf { state.value.rails } }
}

@Composable
internal fun rememberLibraryHomeRailsState(
    /** The arrangement's hidden keys: a hidden pin is not loaded at all (F4). */
    hidden: Set<String> = emptySet(),
    /** Every key the arrangement names, for the `arrangement=` word. */
    arranged: Set<String> = emptySet()
): State<LibraryHomeRailsState> {
    val context = LocalContext.current
    val pins = LibraryHomeRails.pins(context)
    val revision by PinnedRailFeed.revision.collectAsState()
    val bingecat = remember(context) { BingeCatRepository.getInstance(context) }
    val ready = bingecat.isReady()
    // Hold identity is the real mapping, refused token or not. `ready` stays a
    // reload key so recovery re-fires the load, but it must never null the
    // identity: a refused session still owns the holds stored for its mapping.
    val mappedId = bingecat.mappedProfileId()
    // The two filters can be applied only off the main thread (they ask TMDB),
    // so a held rail is published synchronously only when neither is on. With
    // one on, the held cards wait for the first off-main pass rather than
    // flashing a card the viewer's own settings exclude.
    //
    // Collected, not read: a profile switch is one of the facts a rail depends
    // on (spec F4), and `StateFlow.value` in composition would neither observe
    // it nor pass lint.
    val activeProfile by ProfileManager.activeProfile.collectAsState()
    val languageTag = AppLanguage.preferredContentLanguage(context)
    val filtersOn = activeProfile?.kidsMaxAge != null ||
        AppPreferences.getHomeRailHideUpcoming(context)
    val quickScope = PinnedHoldScope(
        profileId = ProfileStorage.activeProfileId(context) ?: activeProfile?.id,
        ceiling = activeProfile?.kidsMaxAge,
        languageTag = languageTag
    )
    val quick = remember(pins, hidden, arranged, mappedId, filtersOn, activeProfile?.id, languageTag) {
        if (filtersOn) {
            skeleton(pins, hidden, arranged)
        } else {
            heldOnly(context, pins, hidden, arranged, mappedId, quickScope)
        }
    }
    return produceState(
        initialValue = quick,
        pins,
        hidden,
        arranged,
        revision,
        ready,
        mappedId,
        activeProfile?.id
    ) {
        val loaded = loadPinnedRails(context, pins, hidden, arranged, mappedId) { state ->
            value = state
        }
        value = loaded
        PinnedRailTrace.record(
            profile = ProfileStorage.activeProfileId(context),
            pins = loaded.outcomes.values.toList(),
            prunedLast = com.kennyb1201.kbstream.data.library.PinnedRailStateStore
                .lastPrunedCount(context)
        )
    }
}

/**
 * The state with no rows: every pin gets its outcome word, hidden pins are
 * named, and nothing is fetched. This is the first frame when a filter has to
 * run before anything can be drawn.
 */
private fun skeleton(
    pins: List<LibraryHomeRailPin>,
    hidden: Set<String>,
    arranged: Set<String>
): LibraryHomeRailsState {
    val outcomes = LinkedHashMap<String, PinnedRailTrace.PinOutcome>()
    val hiddenPins = mutableListOf<LibraryHomeRailPin>()
    pins.forEach { pin ->
        if (pin.key in hidden) {
            hiddenPins += pin
            outcomes[pin.key] = outcomeOf(pin, PinnedRailTrace.OUTCOME_HIDDEN, hidden = true, arranged = arranged)
        } else {
            outcomes[pin.key] = outcomeOf(pin, PinnedRailTrace.OUTCOME_LOADING, arranged = arranged)
        }
    }
    return LibraryHomeRailsState(
        pins = pins,
        hidden = hiddenPins,
        outcomes = outcomes
    )
}

/** The held-first paint: what this profile last drew, before any network. */
private fun heldOnly(
    context: Context,
    pins: List<LibraryHomeRailPin>,
    hidden: Set<String>,
    arranged: Set<String>,
    mappedId: Long?,
    scope: PinnedHoldScope
): LibraryHomeRailsState {
    val now = System.currentTimeMillis()
    val held = PinnedRailHoldStore.holdsIfCached(context)
    val rails = mutableListOf<LibraryHomeRailUi>()
    pins.forEach { pin ->
        if (pin.key in hidden) return@forEach
        val hold = held.firstOrNull { PinnedRailHoldStore.matches(pin, it, mappedId, scope) }
            ?: return@forEach
        val cards = hold.cards.mapNotNull { it.toMeta() }
        if (cards.isEmpty()) return@forEach
        rails += LibraryHomeRailUi(
            pin = pin,
            items = cards,
            held = true,
            outcome = PinnedRailTrace.OUTCOME_HELD,
            heldAgeMs = (now - hold.savedAtMs).coerceAtLeast(0L)
        )
    }
    return skeleton(pins, hidden, arranged).copy(rails = rails)
}

/**
 * Reads every visible pin, publishes each rail as it lands, and returns the
 * complete state.
 *
 * [onProgress] is called once per landed rail (and with the held-first state
 * before the network), so one slow list cannot hold another rail off the screen
 * (F4). The rails are kept in PIN order, so the publish order never changes
 * where the arrangement puts them.
 */
private suspend fun loadPinnedRails(
    context: Context,
    pins: List<LibraryHomeRailPin>,
    hidden: Set<String>,
    arranged: Set<String>,
    mappedId: Long?,
    onProgress: suspend (LibraryHomeRailsState) -> Unit
): LibraryHomeRailsState = withContext(Dispatchers.IO) {
    val tmdb = TmdbRepository.getInstance(context)
    val nowMs = System.currentTimeMillis()
    val holdScope = PinnedHoldScope(
        profileId = ProfileStorage.activeProfileId(context) ?: ProfileManager.activeProfile.value?.id,
        ceiling = tmdb.kidsMaxAge(),
        languageTag = AppLanguage.preferredContentLanguage(context)
    )
    val rails = LinkedHashMap<String, LibraryHomeRailUi>()
    val unreadable = LinkedHashSet<String>()
    val answerOutcomes = HashMap<String, String>()
    val answerReasons = HashMap<String, String?>()

    fun snapshot(settled: Boolean = false): LibraryHomeRailsState {
        val outcomes = LinkedHashMap<String, PinnedRailTrace.PinOutcome>()
        val hiddenPins = mutableListOf<LibraryHomeRailPin>()
        val drawn = mutableListOf<LibraryHomeRailUi>()
        pins.forEach { pin ->
            val rail = rails[pin.key]
            if (pin.key in hidden) hiddenPins += pin
            if (rail != null) drawn += rail
            val outcome = when {
                pin.key in hidden -> PinnedRailTrace.OUTCOME_HIDDEN
                rail != null -> rail.outcome
                answerOutcomes[pin.key] != null -> answerOutcomes.getValue(pin.key)
                settled -> PinnedRailTrace.OUTCOME_UNREADABLE
                else -> PinnedRailTrace.OUTCOME_LOADING
            }
            outcomes[pin.key] = outcomeOf(
                pin = pin,
                outcome = outcome,
                hidden = pin.key in hidden,
                arranged = arranged,
                rail = rail,
                reasonOverride = if (rail == null) answerReasons[pin.key] else null
            )
        }
        return LibraryHomeRailsState(
            pins = pins,
            rails = drawn,
            unreadable = unreadable.toList(),
            hidden = hiddenPins,
            outcomes = outcomes,
            settled = settled
        )
    }

    // The held rows first, with the current filters applied: a held rail may
    // draw nothing under a kids profile, but it is not deleted.
    val heldState = heldFiltered(context, pins, hidden, arranged, mappedId, tmdb, nowMs, holdScope)
    heldState.rails.forEach { rails[it.pin.key] = it }
    heldState.unreadable.forEach { unreadable += it }
    onProgress(snapshot())

    val visible = pins.filterNot { it.key in hidden }
    if (visible.isNotEmpty()) {
        coroutineScope {
            val results = Channel<Pair<LibraryHomeRailPin, PinLoad>>(Channel.UNLIMITED)
            val gate = Semaphore(RAIL_FANOUT)
            visible.forEach { pin ->
                launch {
                    gate.withPermit {
                        results.send(pin to loadOne(context, pin, mappedId, nowMs, tmdb, holdScope))
                    }
                }
            }
            repeat(visible.size) {
                val (pin, load) = results.receive()
                when (load) {
                    is PinLoad.Drawn -> {
                        // A fresh answer replaces the held one; a held answer
                        // replaces nothing unless there was no hold at first
                        // paint (the filters run here, off main).
                        rails[pin.key] = load.rail
                        if (load.rail.held) {
                            answerOutcomes[pin.key] = PinnedRailTrace.OUTCOME_HELD
                            if (load.rail.reason != null) {
                                answerReasons[pin.key] = load.rail.reason
                            }
                        } else {
                            unreadable.remove(pin.name)
                            answerOutcomes[pin.key] = PinnedRailTrace.OUTCOME_LOADED
                            answerReasons.remove(pin.key)
                        }
                    }
                    is PinLoad.Nothing -> {
                        if (load.dropHeld) rails.remove(pin.key)
                        val heldRail = rails[pin.key]
                        // Keep whatever was held; only a read failure with no
                        // held rail is named on Home. Empty answers are answers.
                        if (load.unreadable && (heldRail == null || !heldRail.held)) {
                            unreadable += pin.name
                        }
                        if (heldRail != null && heldRail.held && load.reason != null) {
                            rails[pin.key] = heldRail.copy(reason = load.reason)
                        }
                        answerOutcomes[pin.key] = load.outcome
                        if (load.reason != null) {
                            answerReasons[pin.key] = load.reason
                        } else {
                            answerReasons.remove(pin.key)
                        }
                    }
                }
                onProgress(snapshot())
            }
        }
    }
    snapshot(settled = true)
}

/** One pin's answer: a rail to draw (fresh or held), or nothing at all. */
private sealed class PinLoad {
    data class Drawn(val rail: LibraryHomeRailUi) : PinLoad()
    data class Nothing(
        val outcome: String,
        val reason: String? = null,
        /** True only when the list could not be READ and nothing was held. */
        val unreadable: Boolean = false,
        /** True when this authoritative-empty answer cleared the hold. */
        val dropHeld: Boolean = false
    ) : PinLoad()
}

/**
 * The held rails, with the kids ceiling and the digital filter applied at DRAW
 * time (F3): a held rail that filters to zero under a kids profile draws
 * nothing there, and the hold itself survives.
 */
private suspend fun heldFiltered(
    context: Context,
    pins: List<LibraryHomeRailPin>,
    hidden: Set<String>,
    arranged: Set<String>,
    mappedId: Long?,
    tmdb: TmdbRepository,
    nowMs: Long,
    scope: PinnedHoldScope
): LibraryHomeRailsState {
    val holds = PinnedRailHoldStore.holdsOffMain(context)
    val rails = mutableListOf<LibraryHomeRailUi>()
    pins.forEach { pin ->
        if (pin.key in hidden) return@forEach
        val hold = holds.firstOrNull { PinnedRailHoldStore.matches(pin, it, mappedId, scope) }
            ?: return@forEach
        val metas = hold.cards.mapNotNull { it.toMeta() }
        val items = filtered(metas, tmdb).items
        if (items.isEmpty()) return@forEach
        rails += LibraryHomeRailUi(
            pin = pin,
            items = items,
            held = true,
            outcome = PinnedRailTrace.OUTCOME_HELD,
            heldAgeMs = (nowMs - hold.savedAtMs).coerceAtLeast(0L)
        )
    }
    return skeleton(pins, hidden, arranged).copy(rails = rails)
}

/** One pin's fresh read, with the reason it drew nothing when it did. */
private suspend fun loadOne(
    context: Context,
    pin: LibraryHomeRailPin,
    mappedId: Long?,
    nowMs: Long,
    tmdb: TmdbRepository,
    scope: PinnedHoldScope
): PinLoad {
    val rows = LibraryHomeRailItems.loadOrNull(context, pin)
    if (rows == null) {
        return heldOrNothing(context, pin, mappedId, nowMs, PinnedRailTrace.REASON_NULL_ROWS, scope)
    }
    if (rows.isEmpty()) {
        return heldOrNothing(context, pin, mappedId, nowMs, PinnedRailTrace.REASON_EMPTY, scope)
    }
    val metas = rows.mapNotNull { it.homeRailMeta() }
    if (metas.isEmpty()) {
        return heldOrNothing(context, pin, mappedId, nowMs, PinnedRailTrace.REASON_NO_IDS, scope)
    }
    // The same two passes the held paint runs (see [filtered]): one ceiling, one
    // digital verdict, so rows drawn fresh and rows drawn from a hold can never
    // disagree about what the profile may see.
    val pass = filtered(metas, tmdb)
    val items = pass.items
    if (items.isEmpty()) {
        return heldOrNothing(
            context,
            pin,
            mappedId,
            nowMs,
            pass.reason ?: PinnedRailTrace.REASON_DIGITAL,
            scope
        )
    }
    PinnedRailHoldStore.put(
        context = context,
        pin = pin,
        cards = items.map { it.toHoldCard() },
        mappedId = mappedId,
        nowMs = nowMs,
        scope = scope
    )
    return PinLoad.Drawn(
        LibraryHomeRailUi(
            pin = pin,
            items = items,
            held = false,
            outcome = PinnedRailTrace.OUTCOME_LOADED
        )
    )
}

/**
 * The held rail for [pin] when a fresh read drew nothing, or [PinLoad.Nothing]
 * when there is no hold either.
 *
 * The reason travels with the rail so the diagnostics line can say WHY it is
 * held: a park, a backoff, an empty answer, an emptied filter.
 */
private suspend fun heldOrNothing(
    context: Context,
    pin: LibraryHomeRailPin,
    mappedId: Long?,
    nowMs: Long,
    reason: String,
    scope: PinnedHoldScope
): PinLoad {
    // A fresh read emptied by the ceiling or digital gate must not resurrect a
    // hold: the filter's answer wins and no above-ceiling card may paint.
    if (reason == PinnedRailTrace.REASON_KIDS || reason == PinnedRailTrace.REASON_DIGITAL) {
        return PinLoad.Nothing(
            outcome = PinnedRailTrace.OUTCOME_FILTERED_EMPTY,
            reason = reason
        )
    }
    if (reason in HELD_AUTHORITATIVE_EMPTY_REASONS) {
        if (PinnedRailHoldStore.noteEmptyAnswer(context, pin, mappedId, scope)) {
            return PinLoad.Nothing(
                outcome = PinnedRailTrace.OUTCOME_EMPTY,
                reason = reason,
                dropHeld = true
            )
        }
    }
    val hold = PinnedRailHoldStore.heldOffMain(context, pin, mappedId, scope)
    if (hold == null) {
        return if (reason in HELD_WARNING_FAILURE_REASONS) {
            PinLoad.Nothing(
                outcome = PinnedRailTrace.OUTCOME_UNREADABLE,
                unreadable = true
            )
        } else {
            PinLoad.Nothing(
                outcome = PinnedRailTrace.OUTCOME_EMPTY,
                reason = reason
            )
        }
    }
    val metas = hold.cards.mapNotNull { it.toMeta() }
    if (metas.isEmpty()) {
        return PinLoad.Nothing(
            outcome = if (reason in HELD_WARNING_FAILURE_REASONS) {
                PinnedRailTrace.OUTCOME_UNREADABLE
            } else {
                PinnedRailTrace.OUTCOME_EMPTY
            },
            reason = reason,
            unreadable = reason in HELD_WARNING_FAILURE_REASONS
        )
    }
    return PinLoad.Drawn(
        LibraryHomeRailUi(
            pin = pin,
            items = metas,
            held = true,
            outcome = PinnedRailTrace.OUTCOME_HELD,
            heldAgeMs = (nowMs - hold.savedAtMs).coerceAtLeast(0L),
            reason = reason
        )
    )
}

/** What the two passes left, and which one emptied it when they did. */
internal data class RailPass(val items: List<MetaPreview>, val reason: String? = null)

/**
 * Kids ceiling and digital filter, the two passes a pinned rail already had.
 *
 * One call site, so a held rail and a fresh one are filtered by the same code:
 * the hold store may carry cards read under other settings, and the ceiling is a
 * promise about the PROFILE, not about when the rows arrived (spec F3).
 */
internal suspend fun filtered(metas: List<MetaPreview>, tmdb: TmdbRepository): RailPass {
    if (metas.isEmpty()) return RailPass(metas, PinnedRailTrace.REASON_EMPTY)
    val ceilinged = tmdb.kidsFilterMetas(metas)
    if (ceilinged.isEmpty()) return RailPass(emptyList(), PinnedRailTrace.REASON_KIDS)
    val items = tmdb.filterByHomeAvailabilityById(
        items = ceilinged,
        id = { meta -> meta.id },
        type = { meta -> meta.type },
        releasedYear = { meta -> meta.yearOrNull },
        pinnedLeg = true
    )
    return RailPass(items, if (items.isEmpty()) PinnedRailTrace.REASON_DIGITAL else null)
}

/**
 * One pin's diagnostic word.
 *
 * [rowsSeen] is the rows the fresh read produced, which is what tells a rail
 * that loaded from a BingeCat read that answered nothing. `listRows` names the
 * row read's own exit, so `none` really means "the loader never asked".
 */
private fun outcomeOf(
    pin: LibraryHomeRailPin,
    outcome: String,
    hidden: Boolean = false,
    arranged: Set<String> = emptySet(),
    rail: LibraryHomeRailUi? = null,
    reasonOverride: String? = null
): PinnedRailTrace.PinOutcome = PinnedRailTrace.PinOutcome(
    source = pin.source,
    name = pin.name,
    id = pin.id,
    outcome = outcome,
    rows = rail?.items?.size ?: 0,
    heldAgeMs = rail?.heldAgeMs ?: 0L,
    listRows = if (pin.source == LibrarySource.BINGECAT_LIST.name) {
        PinnedRailTrace.rowsOutcome(pin.id)
    } else {
        "none"
    },
    hidden = hidden,
    arrangement = when {
        hidden -> "hidden"
        pin.key in arranged -> "placed"
        else -> "unplaced"
    },
    reason = rail?.reason ?: reasonOverride ?: when (outcome) {
        PinnedRailTrace.OUTCOME_EMPTY -> PinnedRailTrace.REASON_EMPTY
        PinnedRailTrace.OUTCOME_UNREADABLE -> PinnedRailTrace.REASON_NOT_READY
        else -> null
    }
)

/** One Library row as a rail card (the shape held rows are stored in). */
private fun MetaPreview.toHoldCard(): PinnedRailHoldCard = PinnedRailHoldCard(
    id = id,
    type = type,
    name = name,
    poster = poster,
    releaseInfo = releaseInfo
)

/** A held card as a rail card, or null when it could not be drawn anyway. */
private fun PinnedRailHoldCard.toMeta(): MetaPreview? {
    if (id.isBlank() || name.isBlank()) return null
    return MetaPreview(
        id = id,
        type = type,
        name = name,
        poster = poster,
        releaseInfo = releaseInfo
    )
}

/** The line Home draws for pinned lists that could not be read (Library L1). */
internal fun libraryRailUnreadableLine(names: List<String>): String {
    if (names.isEmpty()) return ""
    val list = names.joinToString(", ")
    return if (names.size == 1) {
        "\"$list\" couldn't be loaded: the list did not answer, or it is too " +
            "large to read in one pass. It is still pinned and returns on its own."
    } else {
        "$list couldn't be loaded: those lists did not answer, or are too large " +
            "to read in one pass. They are still pinned and return on their own."
    }
}

/** Localized version of [libraryRailUnreadableLine] for Home. */
@Composable
internal fun libraryRailUnreadableLineLocalized(names: List<String>): String {
    if (names.isEmpty()) return ""
    val list = names.joinToString(", ")
    return if (names.size == 1) {
        stringResource(R.string.library_rail_unreadable_one, list)
    } else {
        stringResource(R.string.library_rail_unreadable_many, list)
    }
}

/** True when this profile's Trakt session needs a reconnect. */
internal data class TrackerReconnectNotice(
    val needed: Boolean,
    val dismissed: Boolean,
    val onDismiss: () -> Unit
)

/**
 * C1: one dismissible Home line per Trakt refusal, not repeated until the
 * state changes. Dismissal resets when the refusal clears and later returns.
 */
@Composable
internal fun rememberTraktReconnectNotice(): TrackerReconnectNotice {
    val context = LocalContext.current
    val revision by PinnedRailFeed.revision.collectAsState()
    val activeProfile by ProfileManager.activeProfile.collectAsState()
    val needed = remember(context, activeProfile?.id, revision) {
        com.kennyb1201.kbstream.data.trakt.TraktRepository
            .getInstance(context)
            .needsReconnect()
    }
    var dismissed by remember(activeProfile?.id, needed) { mutableStateOf(false) }
    return TrackerReconnectNotice(
        needed = needed,
        dismissed = dismissed,
        onDismiss = { dismissed = true }
    )
}

/** True when a pinned BingeCat list cannot load because BingeCat needs a reconnect. */
@Composable
internal fun rememberBingeCatReconnectNotice(): Boolean {
    val context = LocalContext.current
    val pins = LibraryHomeRails.pins(context)
    val revision by PinnedRailFeed.revision.collectAsState()
    val activeProfile by ProfileManager.activeProfile.collectAsState()
    return remember(pins, revision, activeProfile?.id) {
        pins.any { it.source == LibrarySource.BINGECAT_LIST.name } &&
            BingeCatRepository.getInstance(context).needsReconnect()
    }
}

/** True when BingeCat adoption is blocked by this device's locked sync key ring. */
@Composable
internal fun rememberBingeCatRingLocked(): Boolean {
    val revision by PinnedRailFeed.revision.collectAsState()
    return remember(revision) {
        SyncKeyRing.state != SyncKeyRing.State.UNLOCKED
    }
}

/**
 * One Library row as a rail card.
 *
 * The id is what the detail screen is opened by, so it is the SAME id shape the
 * catalog rails carry: an IMDb id when the row has one (add-ons and every
 * tracker prefer it), otherwise `tmdb:<id>`. A row with neither cannot be
 * opened, so it is dropped rather than drawn as a dead card.
 */
internal fun LibraryItem.homeRailMeta(): MetaPreview? {
    val imdb = imdbId?.takeIf { it.isNotBlank() }
    val tmdb = tmdbId?.takeIf { it > 0 }?.let { "tmdb:$it" }
    val id = imdb ?: tmdb ?: return null
    return MetaPreview(
        id = id,
        type = mediaType,
        name = title,
        poster = posterUrl,
        releaseInfo = year?.toString()
    )
}
