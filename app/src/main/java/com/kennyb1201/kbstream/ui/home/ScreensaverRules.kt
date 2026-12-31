package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.addon.MetaPreview
import com.kennyb1201.kbstream.data.tmdb.TmdbWatchProviderEntry
import com.kennyb1201.kbstream.data.tmdb.WatchProviders
import com.kennyb1201.kbstream.data.tmdb.forKids
import com.kennyb1201.kbstream.data.tmdb.mergedLogoEntries
import java.util.Locale

/*
 * The TV Home screensaver's rules, as pure functions.
 *
 * The overlay is ambient: it cycles Home's own loaded titles as fullscreen
 * backdrop + clearlogo, and nothing on it is clickable. Everything that decides
 * WHICH titles qualify and HOW LONG each one holds lives here rather than in the
 * screen, so the art gate and the cadence are testable without a composition.
 */

/**
 * How long one slide holds the screen.
 *
 * Deliberately longer than the billboard's 6 s default: the billboard is being
 * browsed, so a page that overstays its welcome is in the way, while this is
 * what the room looks at when nobody is watching. The sweep's duration IS this
 * value, so each move lands exactly as the next slide arrives.
 */
internal const val SCREENSAVER_DWELL_MS = 10_000L

/** How long two slides take to dissolve into each other. */
internal const val SCREENSAVER_CROSSFADE_MS = 700

/**
 * How often the idle timer re-reads the last key press.
 *
 * Polling rather than sleeping the whole timeout: a press has to push the
 * deadline out without restarting anything, and a check inside the last second
 * is what stops a key at 4:59 of a 5-minute wait from being rounded away.
 */
internal const val SCREENSAVER_IDLE_POLL_MS = 1_000L

/** The stored wait, in milliseconds, for [minutes] (a value from the rows' chips). */
internal fun screensaverIdleTimeoutMs(minutes: Int): Long =
    minutes.coerceIn(1, 60) * 60_000L

/**
 * Whether the hero's trailer counts as PLAYING for the idle gate.
 *
 * Mounted AND drawing a frame, and nothing else. Field (TV, 2026-11-05): "the
 * screensaver opens and interrupts trailers playing" - the arm gate knew about
 * menus and the top bar and nothing about the trailer, so a long hero trailer
 * watched without touching the remote outlived the idle timeout and the overlay
 * armed over it (and then stopped it, through the suppression path that already
 * existed for exactly that cover).
 *
 * Both halves are load-bearing, in opposite directions:
 *
 *  - a trailer with NO source mounted is not playing. That covers the pre-warm,
 *    a resolve in flight, the identity hold (a cold mint with nothing to mount),
 *    a ladder that gave up, and the backdrop after ENDED. Holding the gate for
 *    any of those would wedge Home awake on a hero that will never play -
 *    settler 4, and the case a `trailerKey != null` test would have got wrong.
 *  - a source mounted but with no frame drawn yet is not playing either: the
 *    pooled player's surface is an unpainted rectangle at that point and the
 *    backdrop is still the picture on screen (see HomeHero's crossfade).
 *
 * There is no pause to consider on the TV hero - the only pause is the ACTIVITY
 * pausing, which already clears `homeResumed` and with it the whole gate.
 */
internal fun heroTrailerPlaying(
    mounted: Boolean,
    frameRendered: Boolean
): Boolean = mounted && frameRendered

/**
 * The idle clock after the hero's trailer-playing state changes.
 *
 * The falling edge - the trailer ended, failed out, or the viewer stopped it -
 * restarts the wait from [nowMs], because the last key press is stale by the end
 * of a long trailer: nothing about watching a four-minute trailer is "idle", and
 * a wait measured from the press before it would find `remaining <= 0` and arm
 * the overlay the instant the picture returned to its backdrop. This is the same
 * restart `exitScreensaver` gives its own dismissing press.
 *
 * Every other report - the rising edge, and any read that does not change the
 * state - leaves the clock alone. Continuously bumping it while playing would
 * turn the timeout into "time since the trailer started" and drift the deadline
 * on every state read; and a rising edge deliberately does not reset either,
 * because starting a trailer is not a press (the key handler already records
 * real ones).
 */
internal fun screensaverIdleClockAfterTrailer(
    wasPlaying: Boolean,
    playing: Boolean,
    nowMs: Long,
    lastKeyAtMs: Long
): Long = if (wasPlaying && !playing) nowMs else lastKeyAtMs

/**
 * The idle clock after the host's blocked gate closes.
 *
 * A dialog, picker, keyboard or rename field closing is activity that produced
 * no key press the screen saw: the wait restarts from [nowMs] rather than
 * arming the overlay the instant the dialog disappears. The rising edge and
 * unchanged reads leave the clock alone, like the trailer hold.
 */
internal fun screensaverIdleClockAfterBlocked(
    wasBlocked: Boolean,
    blocked: Boolean,
    nowMs: Long,
    lastKeyAtMs: Long
): Long = if (wasBlocked && !blocked) nowMs else lastKeyAtMs

/**
 * The idle clock after the pool first becomes ready.
 *
 * A pool can land long after the screen opened (rails, network, a warm pass).
 * The wait must start at pool-ready or the last activity, whichever is later,
 * not at the old screen entry, or a slow load arms the overlay immediately.
 */
internal fun screensaverIdleClockAfterPoolReady(
    wasEmpty: Boolean,
    poolReady: Boolean,
    nowMs: Long,
    lastKeyAtMs: Long
): Long = if (wasEmpty && poolReady) maxOf(lastKeyAtMs, nowMs) else lastKeyAtMs

/**
 * Whether [this] title can be a slide: it has its own clearlogo.
 *
 * The logo is the one piece of art Home already owns, and the one the corner
 * draws unchanged. The BACKDROP is not a gate any more: a rail item's
 * `background` is whatever single image the catalog shipped - for the built-in
 * TMDB rails that is the title's default backdrop, routinely the distributor's
 * promo art with "NEW SEASON" and a service bug burned into it. The screensaver
 * therefore takes its backdrop from the resolved clean artwork instead (see
 * [screensaverCleanSlides]), so requiring a RAW backdrop here would only drop
 * titles whose clean art exists. A title with no logo is still skipped: a bare
 * frame is worse than not showing the title at all. A pool whose items all lack
 * one simply never arms the overlay, which is why Home can be the whole page
 * with no empty state to explain.
 */
internal fun MetaPreview.hasScreensaverArt(): Boolean =
    !logo.isNullOrBlank()

/**
 * The candidate pool for the rails currently on Home, in rail order.
 *
 * Rail order, not focus order and not a ranking: the overlay is a slow tour of
 * the page the viewer left, so it walks the rows top to bottom the way they are
 * drawn. The pool is snapshotted by the caller when the overlay arms - rails
 * reloading underneath it must not reshuffle a show that is already running.
 * These are candidates, not slides: a candidate only becomes one once its clean
 * backdrop has resolved (see [screensaverCleanSlides]).
 */
internal fun screensaverSlides(items: List<MetaPreview>): List<MetaPreview> =
    items
        .filter { it.hasScreensaverArt() }
        // One candidate per TITLE, not per rail slot. Home draws a title on every
        // rail it belongs to, so above this a title in three rails was three
        // candidates - which spent the warm budget on repeats and made the show
        // cycle the same handful of titles. Same identity shape as the
        // billboard's page key, so "movie 1399" and "series 1399" stay two
        // titles while the same title seen twice becomes one.
        .distinctBy { item -> billboardPageKey(item) }

/**
 * How many pool titles the idle wait resolves before the show arms.
 *
 * Thirty slides at ten seconds is five minutes of unique show before the tour
 * cycles - longer than any idle wait it can serve - and it caps both the artwork
 * fetches and the TMDB detail calls a page can cost while nobody is watching.
 */
internal const val SCREENSAVER_PRERESOLVE_LIMIT = 30

/**
 * The items the pre-resolve pass walks: [items]' first
 * [SCREENSAVER_PRERESOLVE_LIMIT], in the order given.
 *
 * Still a prefix OF ITS INPUT, and still pure: the caller samples the pool and
 * hands this a shuffled list (see `warmScreensaverPool`), so successive idle
 * waits warm DIFFERENT titles and the resolved set grows across an evening
 * instead of topping out at the same rail prefix. The bound itself does not
 * move: this is the per-wait budget of artwork fetches and TMDB detail calls,
 * and the variety comes from which titles it is spent on, not from spending
 * more. The rest of the pool keeps its order and simply has no clean art yet -
 * and an unresolved title is never shown with its raw art.
 */
internal fun screensaverPreresolveItems(items: List<MetaPreview>): List<MetaPreview> =
    items.take(SCREENSAVER_PRERESOLVE_LIMIT)

/**
 * The titles one idle wait should spend its resolve budget on: the ones that are
 * NOT warm yet, bounded by [limit] (spec 2026-11-30, screensaver rotation F1).
 *
 * The budget used to be a prefix of a shuffled pool, which mixed warm and cold
 * titles: every already-warm title in the sample was a cache hit that still
 * consumed one of the thirty slots, so once the memo held ~30 titles a wait
 * warmed few or no new ones. The pool could then never grow past what the first
 * evenings happened to warm - and the show, which can only draw what warmed, had
 * the same ~30 titles forever. Filtering first is what makes the budget buy NEW
 * titles: thirty unwarm candidates means thirty new slides, until the pool is
 * exhausted.
 *
 * Still a bound, not a target: a wait with nothing unwarm left warms nothing and
 * costs nothing. The caller samples the pool (shuffles) before handing it here,
 * so the unwarm titles warmed are a different random slice each wait rather than
 * the rail's own order.
 *
 * [isWarm] is the caller's answer - Home asks its backdrop + genre memo, the
 * Browse-shaped pages ask the landscape memo - because "warm" is whatever that
 * surface's arm-time read can actually see.
 */
internal fun screensaverWarmCandidates(
    items: List<MetaPreview>,
    isWarm: (MetaPreview) -> Boolean,
    limit: Int = SCREENSAVER_PRERESOLVE_LIMIT
): List<MetaPreview> = items.asSequence().filterNot(isWarm).take(limit).toList()

/**
 * The slides the overlay shows: [items] whose CLEAN backdrop has resolved, in
 * the same order, with that backdrop in place of the rail item's raw one.
 *
 * Clean or nothing. Falling back to `background` here would put the promo art
 * the fix exists to remove back on screen, so a title whose artwork did not
 * resolve is dropped for this show rather than drawn branded. The clearlogo is
 * untouched: it is the rail item's own, and it is drawn over the backdrop
 * exactly as the hero draws it.
 */
internal fun screensaverCleanSlides(
    items: List<MetaPreview>,
    cleanBackdrop: (MetaPreview) -> String?
): List<MetaPreview> =
    items.mapNotNull { item ->
        val backdrop = cleanBackdrop(item)?.takeIf { it.isNotBlank() }
            ?: return@mapNotNull null
        item.copy(background = backdrop)
    }

/**
 * Between the corner label's genres. A middle dot with a hair of space: the
 * line is tracked capitals, so a plain hyphen would read as a dash between two
 * words rather than as a separator.
 */
internal const val SCREENSAVER_GENRE_SEPARATOR = " · "

/**
 * The genre line the corner shows, or null to show the logo alone.
 *
 * The first TWO genres the title resolved, joined - "Action · Drama" - and only
 * genres that are already known: rail items carry none of their own, so the
 * label comes from a resolved title - either the hero the focus pass resolved,
 * or the idle wait's own pass over the pool. A slide whose title has not
 * resolved yet is drawn without a genre rather than waiting for one - no slide
 * delays the show for a label.
 *
 * Two, not the whole list: the label sits under the wordmark at the wordmark's
 * width, where a title's full genre set is a paragraph rather than a caption.
 * A one-genre title still shows just that one, and a title with no genres still
 * shows no line at all. This is the screensaver's line only - the hero draws
 * its own genre from its detail state and keeps showing one.
 */
internal fun screensaverGenre(genres: List<String>?): String? =
    genres
        ?.asSequence()
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        ?.take(2)
        ?.joinToString(SCREENSAVER_GENRE_SEPARATOR)
        ?.takeIf { it.isNotEmpty() }

/** The title kinds the screensaver's eyebrow can name. */
internal enum class ScreensaverMediaKind {
    SERIES,
    MOVIE
}

/**
 * The screensaver's own media-kind normalizer.
 *
 * Series/tv/show become Series; movie becomes Movie; anything else is unknown
 * and draws no type label. The screensaver must never default an unknown type
 * to Movie the way Browse's artwork helper does: a label that guesses is worse
 * than no label at all.
 */
internal fun screensaverMediaKind(type: String?): ScreensaverMediaKind? =
    when (type?.trim()?.lowercase(Locale.ROOT)) {
        "series", "tv", "show" -> ScreensaverMediaKind.SERIES
        "movie" -> ScreensaverMediaKind.MOVIE
        else -> null
    }

/** The plain type label for tests and callers that need text, not a kind. */
internal fun screensaverTypeLabel(type: String?): String? =
    when (screensaverMediaKind(type)) {
        ScreensaverMediaKind.SERIES -> "Series"
        ScreensaverMediaKind.MOVIE -> "Movie"
        null -> null
    }

/**
 * The corner eyebrow: the localized type label, then the genre line when one
 * has resolved. A genre-less title still shows its type; an unknown type with
 * no genre shows nothing. The overlay uppercases the whole line.
 */
internal fun screensaverEyebrow(typeLabel: String?, genreLine: String?): String? {
    val type = typeLabel?.trim()?.takeIf { it.isNotEmpty() }
    val genre = genreLine?.trim()?.takeIf { it.isNotEmpty() }
    return when {
        type != null && genre != null -> "$type$SCREENSAVER_GENRE_SEPARATOR$genre"
        type != null -> type
        genre != null -> genre
        else -> null
    }
}

/**
 * The one provider the screensaver names beside its eyebrow: the first entry of
 * the existing stream -> rent -> buy merged order. Kids profiles keep Stream
 * only, so a kids title with no stream provider has no provider logo. A null or
 * empty provider answer is no provider.
 */
internal fun screensaverProviderPrimary(
    providers: WatchProviders?,
    kids: Boolean
): TmdbWatchProviderEntry? {
    val usable = if (kids) providers?.forKids() else providers
    return usable?.mergedLogoEntries()?.firstOrNull()
}

/**
 * How long a title that failed to warm is skipped before it may consume a warm
 * slot again. Long enough that a dead add-on title does not eat one of thirty
 * slots every idle wait; short enough that a fixed key or network gets a retry
 * the next day rather than never.
 */
internal const val SCREENSAVER_UNRESOLVABLE_TTL_MS = 24L * 60L * 60L * 1000L

/**
 * Warm-failure negative cache: one key ("<id>:<type>") per unresolvable title.
 * Lookups are pure given [nowMs], so the TTL can be tested without a clock.
 */
internal class ScreensaverWarmNegativeCache(
    private val ttlMs: Long = SCREENSAVER_UNRESOLVABLE_TTL_MS
) {
    private val retryAtMs = mutableMapOf<String, Long>()

    @Synchronized
    fun isBlocked(key: String, nowMs: Long): Boolean {
        val until = retryAtMs[key] ?: return false
        if (nowMs >= until) {
            retryAtMs.remove(key)
            return false
        }
        return true
    }

    @Synchronized
    fun markUnresolvable(key: String, nowMs: Long) {
        retryAtMs[key] = nowMs + ttlMs
    }

    @Synchronized
    fun clear() {
        retryAtMs.clear()
    }

    @Synchronized
    fun size(): Int = retryAtMs.size
}
