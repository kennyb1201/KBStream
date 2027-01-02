package com.kennyb1201.kbstream.data.reporting

import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Build
import android.os.Debug
import android.util.Log
import androidx.compose.ui.graphics.toArgb
import com.kennyb1201.kbstream.BuildConfig
import com.kennyb1201.kbstream.data.addon.AddonManager
import com.kennyb1201.kbstream.data.bingecat.BingeCatTrace
import com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
import com.kennyb1201.kbstream.data.iptv.EpgRefreshDiagnostics
import com.kennyb1201.kbstream.data.iptv.EpgRefreshScheduler
import com.kennyb1201.kbstream.data.iptv.GuideFiles
import com.kennyb1201.kbstream.data.iptv.GuideRefreshPolicy
import com.kennyb1201.kbstream.data.iptv.GuideSourceStamps
import com.kennyb1201.kbstream.data.iptv.db.IptvDatabase
import com.kennyb1201.kbstream.data.iptv.IptvRepository
import com.kennyb1201.kbstream.data.iptv.guideMatchSectionLines
import com.kennyb1201.kbstream.data.iptv.markerMatchesGuideFile
import com.kennyb1201.kbstream.data.library.TasteRatingSubmission
import com.kennyb1201.kbstream.data.mdblist.MdbListClient
import com.kennyb1201.kbstream.data.memory.ImageCacheComposition
import com.kennyb1201.kbstream.data.memory.MemoryPressure
import com.kennyb1201.kbstream.data.sync.AuthSyncTrace
import com.kennyb1201.kbstream.data.sync.HomeOrderSyncTrace
import com.kennyb1201.kbstream.data.sync.IdentityPreload
import com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.homeOrderSyncLine
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.data.sync.SupabaseSync
import com.kennyb1201.kbstream.data.sync.SyncPushDiagnostics
import com.kennyb1201.kbstream.data.format.DateFormats
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.sports.SportsTier1Trace
import com.kennyb1201.kbstream.data.tmdb.HeroArtTrace
import com.kennyb1201.kbstream.data.tmdb.HeroLogoTrace
import com.kennyb1201.kbstream.data.tmdb.TmdbLegMeter
import com.kennyb1201.kbstream.data.trakt.TraktPollTrace
import com.kennyb1201.kbstream.data.youtube.PoTokenTrace
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

/**
 * One-tap "what is actually going on" report.
 *
 * A TV app has no console and no web inspector: when the user says "sync
 * stopped again" or "it was weird on the Fire Stick", the only cheap evidence
 * is (a) the build identity, (b) the device, (c) the sync layer's own health,
 * and (d) the non-fatals that were swallowed defensively. This gathers all of
 * it into one text block, copies it to the clipboard, and mirrors it to
 * logcat under [LOGCAT_TAG] so `adb logcat -s DIAGNOSTICS` retrieves it.
 */
object Diagnostics {

    /** Greppable logcat tag: adb logcat -s DIAGNOSTICS */
    const val LOGCAT_TAG = "DIAGNOSTICS"

    private const val MAX_OUTBOX_ROWS = 10
    private const val LOGCAT_CHUNK = 1500

    /** A cache entry or database smaller than this is not worth naming. */
    private const val STORAGE_MIN_BYTES = 1L * 1024 * 1024

    /** How many pull outcomes the `sync auth:` line carries before it stops. */
    private const val MAX_AUTH_SYNC_EVENTS = 6

    /** The session rows the `sync auth:` line reports on (never the TVDB token). */
    private val AUTH_SYNC_KEYS = setOf(
        "simkl_auth",
        "trakt_auth",
        "bingecat_auth",
        "kitsu_auth",
        "mal_auth",
        "anilist_auth"
    )

    /** Entries named per storage line, before the rest is summed as `other`. */
    private const val MAX_CACHE_ENTRIES = 8
    private const val MAX_DB_ENTRIES = 6

    /**
     * The label family the sports hub's matching pass records under (see
     * [sportsLine]) - the four stages as durations and three counts.
     */
    private const val SPORTS_PREFIX = "sports.match."



    /**
     * One report, with the moment it was generated.
     *
     * [generatedAt] is the SAME instant the `generated:` line was formatted
     * from, not a second clock read: the status row prints its time of day, and
     * the whole point of printing it (spec 2026-11-12) is that the row and the
     * pasted text can never disagree about how fresh the report is.
     */
    internal data class Report(
        val text: String,
        val generatedAt: Long,
        /**
         * The same report, split into the named blocks the clipboard budget
         * trims by (spec 2026-12-01). [text] is always these joined in order -
         * the file and logcat take it verbatim, the clipboard takes
         * [DiagnosticsClipboard.clip] of it.
         */
        val sections: List<DiagnosticsSection> = emptyList()
    )

    /**
     * What the clipboard actually did.
     *
     * It used to return `Unit` and swallow the failure into a log line, so the
     * Settings row said "copied" whether or not anything reached the clipboard -
     * which is how a TCL kept pasting an hour-old report while the screen said
     * the copy succeeded.
     */
    sealed interface CopyResult {
        data object Copied : CopyResult
        data class Failed(val reason: String) : CopyResult
    }

    internal suspend fun build(context: Context): Report {
        val app = context.applicationContext
        // Sectioned, not a plain StringBuilder: the clipboard budget trims by
        // block, and the FILE still takes the whole of it (spec 2026-12-01).
        val report = DiagnosticsSections()
        // H4: one section throwing degrades that section only. Cancellation
        // still propagates; anything else becomes an honest line in the paste.
        suspend fun safe(section: String, block: suspend () -> Unit) {
            try {
                block()
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (error: Throwable) {
                report.appendLine("$section: unavailable (${error.javaClass.simpleName})")
            }
        }
        // The header is never trimmed: build identity, profile, time and the
        // meters below are the first thing a paste is read for.
        report.begin("header", protected = true)
        val generatedAt = System.currentTimeMillis()
        // The PERSISTED read park, read once for the line further down (F1.3,
        // spec 2026-12-01): the same value `restoreReadParkOnce` trusts, so a
        // paste taken in any process agrees with what the next one restores.
        val (readParkUntilMs, readParkLimitName) =
            com.kennyb1201.kbstream.data.simkl.SimklRepository.readParkStatus(app)

        report.appendLine("KBStream diagnostics")
        report.appendLine("generated: ${DateFormats.time(generatedAt, DateFormats.DATE_TIME_SECONDS)}")
        // The build's own facts. There is exactly one MPV library (the
        // fortunasxp/mpv-android-libdovi AAR fetched into app/libs/ - see
        // app/build.gradle.kts), and the player names it on its own log line
        // when the engine comes up, so the build line carries the version, the
        // code and the sha and nothing else.
        report.appendLine("build: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) " +
            "sha ${BuildConfig.GIT_SHA.take(7)}")
        report.appendLine(deviceLine(app))
        report.appendLine(memoryLine())
        report.appendLine(ProcessStartTrace.line(app))
        // F1 of the 2026-11-14 scrolling spec. Three facts the report could not
        // state before, and the whole argument over what to fix needs all
        // three: the pixels the UI is actually rendering at (a 4K framebuffer
        // is four times the fill-rate of 1080p), what the decoded-bitmap cache
        // is holding against its cap, and what the loader actually did on the
        // way to a paste - served from memory, decoded from disk, or fetched,
        // at what sizes. "My scrolling is janky" used to be answered from the
        // log of a build nobody could read; this is the line that answers it.
        report.appendLine(displayLine(app))
        imageCacheLine(app)?.let { report.appendLine(it) }
        ImageLoadTrace.lines().forEach { report.appendLine("image: $it") }
        com.kennyb1201.kbstream.ui.components.ArtWarm.line()?.let {
            report.appendLine("image: $it")
        }
        // The rail items' recomposition count (spec 2026-11-16, round three F4;
        // S1 in dig four). Printed beside the image lines because the two are
        // read together: a walk whose decodes fell but whose item count is
        // per-step is a recomposition problem, not a decode one.
        // Each line names its own surface ("recomp: guide items=…"), so the
        // prefix that used to say "home: " was wrong the moment a second
        // surface started counting.
        RecompositionTrace.lines().forEach { report.appendLine(it) }
        report.appendLine(accountLine(app))
        report.appendLine(SupabaseSync.authDiagnosticsLine())
        report.appendLine(profileLine())
        report.appendLine(IdentityPreload.line(app))
        report.appendLine(avatarLine())
        report.appendLine(cleanupLine(app))
        // What each repeating poll is doing, and when it last fired (spec
        // 2026-12-08). Beside cleanup and sync because that is the question it
        // answers: a paste taken after a viewer left a screen says whether a
        // loop stayed behind, and a battery or data complaint has one line to
        // point at instead of every poller at once.
        report.appendLine(PollerRegistry.line())
        report.appendLine(syncLine(app))
        // The MDBList key's day, directly after sync: that is where a capture's
        // reader looks for it (counts only, never key material).
        report.appendLine(MdbListClient.localBudgetLine(app))
        // F9 (release blocker spec 2026-12-11): which encryption the stored
        // sign-ins got. No values, no store names - "plain:2" is enough to say
        // a device is in the fallback, which is the question a paste answers.
        report.appendLine(
            "tokenStore=" + com.kennyb1201.kbstream.data.security.SecureTokenStore.healthWord()
        )
        // AniList's client id as THIS BUILD carries it (2026-12-12). It is public -
        // it is in every authorize URL the app prints and encodes into a QR - and
        // the field failure it answers was a build compiled with a retired id:
        // anilist.co refused the authorize page with `invalid_client`, and no paste
        // said which id the APK was asking as. The backend's own line lives in the
        // exchange function; this is the other half of that comparison.
        report.appendLine(
            "anilist client=" + com.kennyb1201.kbstream.data.anime.AniListConfig.clientId.ifBlank {
                "none"
            }
        )
        // The tracker sessions' half of the sync section: which auth rows this
        // device published on its last push, and what it did with each pulled
        // one. The blobs are skipped silently when a profile never connected a
        // leg, so without this line a capture reads the same whether the row was
        // filtered out or the whole sync was broken (spec 2026-11-13, F6.2/F6.3).
        report.appendLine(authSyncLine(context))
        // The home manager's arrangement, per key (spec 2026-11-27): a rail
        // moved on the phone that never arrives on the TV used to read the same
        // whether the push never queued or the guard rejected the pull. This is
        // the one line that tells the two legs apart.
        report.appendLine(homeOrderLine(app))
        report.begin("local")
        safe("local") {
            report.appendLine(localLine(app))
            report.appendLine(storageLine(app))
            report.appendLine(accentLine(app))
            markerLines(app).forEach { report.appendLine(it) }
        }
        // What each configured guide source actually holds: channels, the
        // programs inside the window the guide reads, and whether a stored
        // validator would make the next refresh a conditional fetch. "Channels
        // with no programs" and "validators hiding the import" are the two
        // states a "No program data" report could not be told apart from a
        // healthy guide without this line (see IptvRepository.guideStateRows).
        report.begin("guide")
        guideLine(app)?.let { report.appendLine(it) }
        // ...and WHY the last refresh left it in that state. The guide line
        // above proves the programs are gone; it cannot say whether the
        // background worker is even scheduled (Fire OS, Doze, a cancelled
        // request), whether the refresh is failing, or whether the entry check
        // would import on the next open. Those are the three causes the field
        // report (2026-11-12, Fire Stick) had to be guessed at between - see
        // [guideRefreshLine].
        guideRefreshLine(app)?.let { report.appendLine(it) }
        // ...and which playlist channels those sources actually resolve. The
        // guide lines above are per SOURCE, so they cannot answer "what are we
        // missing?" - a capture of blank rows had to be turned into a
        // missing-channel list by hand, or not at all. This is that list (see
        // data/iptv/GuideMatchReport.kt): counts, the first source that resolved each
        // channel, and every channel nothing resolved. It reads the cached
        // lineup and the guide snapshots only - a diagnostics capture must
        // never change the state it reports.
        // The one section that can grow without a ring cap: every unmatched
        // playlist channel is listed. On a big playlist it is this block that
        // made the report 1.5 MB, so it is also the first the clipboard trims.
        report.begin("guide-match")
        guideMatchLines(app).forEach { report.appendLine(it) }
        // ...and how the guide's hot reads are planned. The state line says what
        // is stored; a plan saying SCAN epg_programs says the reads that find it
        // are paying for a missing index. Plans only - never a row read.
        report.begin("guide-plan")
        safe("guide-plan") {
            guideQueryPlanLine(app)?.let { report.appendLine(it) }
        }
        // H6: playlist counts/status/age beside guide freshness. Hosts only.
        report.begin("playlist")
        safe("playlist") {
            runCatching {
                IptvRepository.shared(app).playlistDiagnosticsLines()
            }.getOrNull()?.forEach { report.appendLine(it) }
        }
        // The axis anchor decisions (spec 2026-12-16, F1): one line per entry
        // and sidebar-Right, so a stale axis can be read without a full paste.
        if (GuideAxisTrace.lines().isNotEmpty()) {
            report.begin("guide-axis")
            GuideAxisTrace.lines().forEach { report.appendLine(it) }
        }
        // ...and what the guide's FOCUS did on the way in: whether the entry grab
        // was armed at all, whether it landed or exhausted, which guard stood it
        // down, and whether a sidebar collapse hid the sidebar with it. The
        // guide's GUIDE lines used to be logcat-only, so the first-enter repro's
        // capture carried no focus evidence whatsoever - "landed", "exhausted"
        // and "never armed" could not be told apart from the paste (see
        // [GuideTrace]). Absent until the guide has been opened, so a report from
        // a session that never entered it keeps the length it had.
        report.begin("events")
        safe("events") {
            GuideTrace.lines().forEach { report.appendLine("guide: $it") }
            report.appendLine(addonLine(app))
        }
        // How the last source fetch ordered its results, and why the head of the
        // list is the head: the two rules that outrank every quality label
        // (playability, availability) are invisible in the picker itself.
        StreamRankReport.lines().forEach { report.appendLine(it) }
        // SourcePicker duplicate-key fix (Batch A3): counts and path words for
        // the last picker key builds, so a duplicate-key crash is provable from
        // the paste alone. Absent until a picker has built its keys.
        PickerKeyTrace.lines().forEach { report.appendLine(it) }
        // What the TorBox key last did: how many sources carried an infohash,
        // how many TorBox answered for, and how many of those it holds. Both
        // TorBox features fail soft (no chip, no library rows, no message), so
        // this line is the only place a capture can tell "no source had a
        // hash" from "the key was rejected" (see TorBoxTrace).
        TorBoxTrace.lines().forEach { report.appendLine("torbox: $it") }
        TorBoxDiagnostics.lines().forEach { report.appendLine(it) }
        // The Instant funnel for this process (spec F4): rows seen, distinct
        // hashes, hashes the check asked about, how many TorBox held, and how
        // many resolves got a torrent and a link. Absent until a list with a
        // hash in it was checked, so a session with no TorBox traffic keeps the
        // report's length.
        TorBoxFunnel.line()?.let { report.appendLine("torbox: funnel $it") }
        // Batch E: ResolveStory outcome counts in the paste, so a field report
        // says how often each resolve answer happened without reading the ring.
        ResolveStory.outcomeCountsLine().let { counts ->
            if (counts != "none") report.appendLine("torbox: resolve outcomes $counts")
        }
        // Why each press-of-Play collection closed (spec F6): `fast-good` is a
        // good-enough source closing it in 1.5 s, `wait-expired` is the viewer's
        // Auto-play Wait being spent, `all-answered` is every add-on having
        // answered. This is the line a "loading is slow" paste is read from.
        AutoplayGraceTrace.lines().forEach { report.appendLine("autoplay: $it") }
        report.appendLine(com.kennyb1201.kbstream.data.player.HostFailureMemory.statusLine(generatedAt))
        // What the BingeCat connection last did: connected, the mapped BingeCat
        // profile, when it last revalidated, the last error class and the cached
        // counts. Both halves fail soft (a 429 leaves Library alone, an unmapped
        // profile makes no request), so this line is the only place a capture can
        // tell "never connected" from "connected, unmapped" from "mapped, 429".
        BingeCatTrace.lines().forEach { report.appendLine("bingecat: $it") }
        // What this session spent per API (F7, spec 2026-11-20). Counted at
        // BaseHttpClient, the one client every data API derives from, so it is
        // the line that proves a call-volume cut actually cut calls: a cold
        // start with nothing changed on the trackers should read one activities
        // call each and no section fetches, and any regression lands here before
        // it lands in a quota. Counters are per process.
        // The meters are header: how many calls each service got, which leg
        // spent them, and the day's Simkl envelope. Never trimmed.
        report.begin("meters", protected = true)
        safe("meters") {
            report.appendLine(ApiCallMeter.line())
        }
        // ...and WHICH TMDB leg spent its 77% (F0, spec 2026-11-30). The line
        // above says how many calls TMDB got; this one says whether they were
        // first-touch detail (untouched by the cut), a kids rail deepening
        // (capped), or hero `/images` (untouched) - which is the difference
        // between a measured saving and a claimed one. Per process, like the
        // line above it.
        report.appendLine(TmdbLegMeter.line())
        // ...and WHICH BingeCat leg spent its half (F0, spec 2026-11-30). The
        // history walk is the leg that spec caches, and `historyPages /
        // historyWalk` is the one number no code can answer - so the line lands
        // BEFORE the cut, and the after-paste has something to be compared with.
        // Per process, like the line above it.
        report.appendLine(
            com.kennyb1201.kbstream.data.bingecat.BingeCatLegMeter.line()
        )
        // ...and the last WALK's outcome beside it (spec 2026-12-08, F2). The
        // leg line says `historyWalk=3 historyPages=106 historyCached=0`; this
        // one says whether those three walks each died at page 35, whether any
        // resumed, and whether a park is what is holding the next one back.
        com.kennyb1201.kbstream.data.bingecat.BingeCatWalkTrace.line()?.let { walkLine ->
            report.appendLine(walkLine)
        }
        // ...and WHICH Simkl leg spent it (F0, spec 2026-11-30). The line above
        // is one total per service; a volume cut is only verifiable against the
        // legs, so a paste can show the fall is in cwFetch/cwPages rather than
        // in scrobbles or ratings, which a viewer drives. Per process, like the
        // line above it.
        report.appendLine(
            com.kennyb1201.kbstream.data.simkl.SimklLegMeter.line()
        )
        // ...and the DAY's spend in REQUESTS against the account envelope (F5,
        // spec 2026-12-01, the daily budget). The line above is events and resets
        // with the process; this one is requests, persists per Simkl account and
        // survives a restart, so the two differ by design: a `mov=32` leg line is
        // 64 requests on the budget line on the same paste. The breakdown beside
        // the total attributes a 429 to a leg instead of to a number.
        report.appendLine(
            com.kennyb1201.kbstream.data.simkl.SimklDailyBudget.line(
                use24Hour = AppPreferences.getUse24HourClock(app)
            )
        )
        // The launch breakdown, printed explicitly: it is the one set of samples
        // the perf summary's ranking below is most likely to crowd out.
        report.begin("launch")
        startupLine()?.let { report.appendLine(it) }
        LaunchSplashTrace.lines().forEach { report.appendLine("splash: $it") }
        // ...and how much of the rail pass in that line was waiting rather
        // than work. `homeRailReconcile` is a total of a 2.5 s settle, the
        // stand-aside that keeps the pass off a walk, and a few reads, so the
        // bare figure reads as eight seconds of reconciling when the pass spent
        // most of it deliberately out of the way (see RailReconcileTrace).
        // Next to the breakdown for exactly that reason: the total is the line
        // a thought about it starts from. Absent when no pass has finished.
        RailReconcileTrace.line()?.let { report.appendLine(it) }
        // ...and one line per source it read (spec 2026-12-11, F5): which came
        // from this process's own answer (`hit`), which was asked (`net`), and
        // which did not answer at all (`skip`). The workload budget is per
        // source, so the figure has to be too.
        RailReconcileTrace.sourceLines().forEach { report.appendLine(it) }
        // What asked the hero lane, how long it stood aside, and who went
        // anyway (F2). Absent until a bulk pass has asked.
        HeroLaneWorkTrace.line()?.let { report.appendLine(it) }
        playbackLine()?.let { report.appendLine(it) }
        // D1: live TV state, preview lease hand-off, zap never-ready span,
        // micro/real stall split and trims that landed during playback.
        report.appendLine(LivePlaybackDiagnostics.line())
        // Playback heap breakdown: allocator / image / GC delta / buffer bytes,
        // plus fetch-lane and DV pending-copy profiling counters.
        playbackHeapLine(app)?.let { report.appendLine(it) }
        searchLine()?.let { report.appendLine(it) }
        // Merged TVDB search leg: one counts-only search.tvdb line per wave.
        com.kennyb1201.kbstream.data.reporting.TvdbSearchDiagnostics.line()
            ?.let { report.appendLine(it) }
        // Skip-segment lookups: counts-only intro.lookup line(s), one per playback
        // lookup (spec 2026-12-16, §6).
        com.kennyb1201.kbstream.data.reporting.IntroDbLookupDiagnostics.lines()
            .forEach { report.appendLine(it) }
        // The recovery ladder in between the two lines around it: which decoder
        // failure happened, and whether the session changed engines. Absent on a
        // session whose player never had a decoder problem (see
        // PlaybackEngineTrace), so a clean report stays short.
        PlaybackEngineTrace.summary()?.let { report.appendLine(it) }
        // Appearance C2: Night Mode proof (state, strength, actual path).
        NightModeTrace.line()?.let { report.appendLine(it) }
        // Batch F5: counts-only playback decisions (routing reason, aspect mode,
        // DV suppression by track kind) — never titles or URLs.
        com.kennyb1201.kbstream.data.player.PlaybackDecisionDiagnostics.summary()
            ?.let { report.appendLine(it) }
        // Frame-rate matching, which the report could not show at all: the
        // panel, what was asked for and what the panel answered. Absent on a
        // report whose install never got a panel line (see AfrTrace), so it
        // never reads as "AFR failed" when nothing played.
        AfrTrace.lines().forEach { report.appendLine(it) }
        // What the last sports-hub matching pass cost, stage by stage. These
        // PerfTrace samples are the only place the figures live - logcat is
        // exactly what is not reachable from the couch, so the pass a viewer
        // reports as "it takes a minute to find the channels" travels with the
        // report. Absent until the hub has run (see [sportsLine]).
        sportsLine()?.let { report.appendLine(it) }
        // ...and the tier-1 ledger behind that line: per matchup, what the guide
        // search answered and which gate dropped what, then per card which tier
        // produced each feed. The line above says a pass ran and what it cost;
        // this says why a guide row the viewer can see on the grid never reached
        // their card, which is the question a "the working feed isn't listed"
        // report actually asks (see SportsTier1Ledger). It names the rows it
        // dropped - channel id and program title - on purpose: a gate cannot be
        // identified without them, and every one of them is already in logcat
        // under the same tag. Last pass only, capped.
        SportsTier1Trace.block()?.lines()?.forEach { line -> report.appendLine(line) }
        report.begin("surfaces")
        artLine()?.let { report.appendLine(it) }
        heroArtLine()?.let { report.appendLine(it) }
        // ...and what the hero's clear-logo DRAWS did with what those resolves
        // handed over (spec 2026-11-24, F1). The line above is the resolve: it
        // can say `logo=true` for a title whose logo draws as a solid slab,
        // because a handed-over URL is not a painted bitmap. This block is the
        // draw - the masked file, the layer, the decoded size, the bitmap's own
        // config and the dark-mark verdict - which is what settles a white slab
        // as a decode (RGB_565) or a file (ARGB_8888/HARDWARE). It turns over
        // only on hero paints, so it survives the walk to Settings that evicts
        // the four-entry resolve trace. Absent until the hero has painted a
        // logo.
        heroLogoLine()?.let { report.appendLine(it) }
        // What the hidden-titles filter decided for each Continue Watching card,
        // and the identity it decided by. The rails log the same title's meta id
        // and drop it correctly, so a hidden title surviving on CW could not be
        // explained from a capture: the card's own (type, show title, ids) is
        // built from history and tracker feeds, and may name the show
        // differently from the rail beside it (see [CwFilterTrace] and the
        // `cw.filter:` spec). Absent until Home has filtered a rail.
        CwFilterTrace.lines().forEach { report.appendLine(it) }
        // What the kids GATE read for each title it decided, and where that
        // rating came from (spec 2026-11-30, F3). South Park's `TV-Y` sailed
        // under a strict PG ceiling and no capture could say which rating the
        // filter saw or which country it came from - the chain logged nothing.
        // `gate=-` beside a `fallback=` is the case to look for: no US entry, so
        // the gate dropped the foreign rating on purpose while Detail still
        // displays it. Absent until a kids profile has filtered a rail.
        KidsCertTrace.lines().forEach { report.appendLine(it) }
        // ...and what the RAIL itself did with that evaluation (spec 2026-11-24,
        // F1): one `cwload: build=… t=+…` line per stage of each Continue
        // Watching load - the seed, each publish with its cards-with-art count,
        // the first paint, and whether the art settled or timed out. `homeload:`
        // is the latest value per label, so it could not say when the rail
        // painted or whether the paint it showed belonged to the same load as
        // the publish beside it; these records carry their own build id for
        // exactly that. Absent until Home has loaded a rail.
        CwLoadTrace.lines().forEach { report.appendLine("cwload: $it") }
        report.appendLine("cwload: ${CwLoadTrace.countersLine()}")
        // ...and why a show the viewer expected is NOT there (spec 2026-12-11, CW
        // unmark F5): show id, furthest local watched, the tallies behind the
        // verdict and the reason word. The unmark field paste had no line about
        // the missing show at all, so four different causes looked identical.
        CwLoadTrace.skipLines().forEach { report.appendLine("cw.skip: $it") }
        // The CW rail's position and churn (spec 2026-12-11, F1/F3), one line per
        // event, protected: a paste with the clipboard trim must still carry
        // them. `cwCompose:` says where the rail sat when a load published,
        // composed and painted - the 44-second gap in the 6898 paste was between
        // two of those and nothing in the report could name it. `cwFeed:` names
        // the tracker leg behind every late publish, and `cwSeason:` the
        // build's net lookups against their budget.
        if (CwComposeTrace.lines().isNotEmpty()) {
            report.begin("cw-compose", protected = true)
            CwComposeTrace.lines().forEach { report.appendLine(it) }
        }
        // What the Continue Watching / Upcoming evaluation last decided, per show
        // and per leg: which shows the CW leg skipped and why (watched vs aired),
        // which it kept, and what the caught-up blob said when leg (c) read it
        // (blob age vs last watched write). The UPCOMING_DIAG lines used to be
        // logcat-only, so a paste could not say whether a missing show was never
        // evaluated or evaluated and skipped (see [UpcomingDiagTrace]). Absent
        // until Home has evaluated a rail.
        //
        // The leg summaries print FIRST and separately: they are one line per
        // leg (the candidate sets, the buckets, the blob's ages) and the ring
        // below is library-scale per-show detail, so sharing one eviction
        // budget pushed every summary out of a two-build refresh's paste. Same
        // `upcoming: ` prefix for both, so the block still reads as one.
        UpcomingDiagTrace.summaries().forEach { report.appendLine("upcoming: $it") }
        UpcomingDiagTrace.lines().forEach { report.appendLine("upcoming: $it") }
        // What the Home billboard last dealt and what the Spotlight tracker last
        // held. Two open TV reports live entirely in this state - a billboard
        // that vanishes (empty feed, or pages that never settled) and cards that
        // never expand on a 2s dwell (a tracker with no snapshot, a guard, or a
        // failed entry claim) - and none of it reached the paste before (see
        // [SpotlightDiagTrace]). The last snapshot is printed even though the
        // card has long blurred: COPY DIAGNOSTICS is taken from Settings. Absent
        // until Home has dealt a billboard or a card has taken focus.
        SpotlightDiagTrace.summaries().forEach { report.appendLine(it) }
        SpotlightDiagTrace.lines().forEach { report.appendLine(it) }
        // Per-surface language verdicts (2026-12-25, Batch C): one `lang.rail:`
        // line per billboard / addon catalog rail / grid with droppedForeign=N,
        // and Top Today reported as droppedForeign=exempt (ranking exemption).
        HomeLanguageTrace.lines().forEach { report.appendLine(it) }
        // What each pinned Library rail's rows CARRIED as art, per load. A
        // Trakt rail drawn title-only is either a read that shipped no poster
        // URL or one that shipped URLs that do not load - and only the rail can
        // tell those apart (see [LibraryRailArtTrace]). Absent until a pinned
        // rail has loaded.
        LibraryRailArtTrace.lines().forEach { report.appendLine(it) }
        // Every Library strip-to-pane and return landing outcome, one line per
        // press: why a Down from the sort row landed, stayed or failed (see
        // [LibraryFocusTrace]). Absent until the viewer presses below the strip.
        LibraryFocusTrace.lines().forEach { report.appendLine(it) }
        // The badge line of a press-of-Play resolve, which does not wait for
        // badges (spec 2026-12-11, F3). Its `awaitedMs=0` is the number the
        // autoplay budget is checked against; the picker's own `badges:` line
        // still prints inside the rank report. Absent until such a press.
        BadgeTrace.lines().forEach { report.appendLine(it) }
        // The row auto-play actually started and the mechanism that chose it
        // (spec 2026-12-11, F2): the collection line names only its HEAD, and
        // the two are different rows. Absent until a press has picked one.
        AutoplayPickTrace.lines().forEach { report.appendLine(it) }
        // Every pinned Library rail's outcome on the last Home load (spec
        // 2026-12-10, F6): one line per pin naming pin-gone vs empty vs hidden
        // vs held vs loaded, with the row read's own exit. Below them, the last
        // PRUNE and the last stamped sync adoption - the two events that can
        // take a pin away, kept after the fact so a paste taken later still
        // names what did it. These are the lines the "my BingeCat lists are
        // gone from Home" report could not answer from before.
        report.begin("pinned-rails", protected = true)
        PinnedRailTrace.lines().forEach { report.appendLine(it) }
        // Drilldown counts only (Drilldowns G6): rails painted/failed, paging
        // depth, mapped genre ids per media type, and pin scope. No titles/URLs.
        DrilldownsTrace.lines().forEach { report.appendLine(it) }
        runCatching {
            com.kennyb1201.kbstream.data.library.PinnedRailStateStore
                .lastReconcile(app)?.let { report.appendLine(it) }
            com.kennyb1201.kbstream.data.library.PinnedRailStateStore
                .lastSync(app)?.let { report.appendLine(it) }
        }
        // What the detail page's vertical focus last did: one line per chain
        // move (row, direction, target, landed or fell through), the top
        // landing's exhaustion, the toggle's and the Media row's internal
        // handoffs, the hand-back verdict and the entry landing. Those presses
        // fail by consuming the key and moving nothing, and the page's own
        // lines are logcat - which the release APK does not carry (see
        // [DetailTrace]). Absent until something on Detail has been moved on,
        // so the rest of a report is unchanged.
        DetailTrace.lines().forEach { report.appendLine("detail: $it") }
        // Batch D (spec 2026-12-18): one bounded `detail.tags:` line for the
        // last Detail open - counts, source/completeness and flags only, never
        // keyword names. Absent until a Detail page has opened.
        DetailTagsDiagnostics.line()?.let { report.appendLine(it) }
        // Batch C (spec 2026-12-19): one bounded `detail.ratings:` line for the
        // last Ratings tab view - counts, source and focused S/E only, never
        // titles. Absent until the Ratings tab has been opened.
        DetailRatingsDiagnostics.line()?.let { report.appendLine(it) }
        // Batch D (screensaver spec 2026-12-31): one bounded `screensaver:` line
        // per arm - surface, profile, candidates, warmed, shown-set, drawn and
        // topped-up counts only. Absent until the screensaver has armed.
        ScreensaverDiagnostics.lines().forEach { report.appendLine(it) }
        // The TVDB episode-order picker's own lines (spec 2026-12-14, F0;
        // printed in the paste 2026-12-15): one `tvdb.orders configured=...
        // reason=...` per Detail open and one `tvdb key=... fallback=...
        // http=<code>` per login - the leg, the tvdb id, the option count, the
        // reason and the HTTP code, never a key or a PIN. They used to go to logcat only, and a paste carries
        // no logcat, so a dead picker left no evidence in a report. Absent
        // until a Detail open has asked TVDB, so the rest of a report is
        // unchanged.
        if (TvdbTrace.lines().isNotEmpty()) {
            report.begin("tvdb")
            // Counts only, no show ids (spec 2026-12-16, F4): how many choices
            // and tombstones this profile holds, and how old the last pull is.
            report.appendLine(
                com.kennyb1201.kbstream.data.tvdb.TvdbOrderStore.syncDiagnosticsLine(
                    app,
                    SupabaseSync.lastPullAtMs.value
                )
            )
            TvdbTrace.lines().forEach { report.appendLine(it) }
        }
        // What the review rail's two legs last did, in one line per Detail open
        // (spec 2026-11-22, F3): the TMDB count and Trakt's count - or why it
        // answered nothing. A thin rail was a publish race between the two, and
        // nothing in the paste could tell that from a leg that never fired.
        // Absent until a Detail page has loaded.
        report.begin("loads")
        ReviewsTrace.summary()?.let { report.appendLine(it) }
        // ...and the watched-episode half of the same page (spec 2026-12-02):
        // one line per tracker leg's outcome plus the merge's own publish. The
        // field report was an eye on the poster with bare episode cards on the
        // TV while the phone ticked them, and every line needed to answer it -
        // `watched leg … answered=` and the merge's counts - was logcat-only.
        // `no-answer` is a leg that could not read the show (a 429 park with no
        // snapshot, no token, a failed fetch); `swap=held` means a complete set
        // was kept and only the local slice moved. Absent until Detail has read
        // a series.
        WatchedKeysTrace.summary()?.let { report.appendLine(it) }
        // Batch A (2026-12-30): the tab default's presence answer - legs
        // answered/failed/parked, verdict, entry kind and tab chosen.
        DetailPresenceTrace.summary()?.let { report.appendLine(it) }
        // F1 (spec 2026-11-15): the detail load's legs in ONE line - first paint,
        // the TMDB fetch, the addons list, the Simkl round-trip, and the tail
        // that ran after the page was visible. `detail.load` alone cannot say
        // whether a 2.5s open was a slow paint or a slow tail, and the perf
        // summary above ranks by total, so on a busy session its top six can
        // push every one of these out. Absent until a detail page has loaded.
        PerfTrace.latestByPrefix("detail.").takeIf { it.isNotEmpty() }?.let { legs ->
            report.appendLine(
                "detailload: " + legs.joinToString(" ") { (label, ms) ->
                    "${label.removePrefix("detail.")}=${ms}ms"
                }
            )
        }
        // F1/S5 (spec 2026-11-15, Home load): the load's split, from the pin for
        // the same reason the startup phases are pinned - Home's own artwork
        // lookups fill the 400-sample ring before the report can be taken, so
        // reading this from the ring meant the figures were missing exactly on
        // the cold entry worth reporting. The ring is the fallback for a report
        // taken before Home has started building.
        val homeLegs = PerfTrace.pinnedHome().takeIf { it.isNotEmpty() }
            ?: PerfTrace.latestByPrefix("home.")
        if (homeLegs.isNotEmpty()) {
            // Tagged with the build the pin describes, so a line can never read
            // as one build's figures when a leg it does not name is the previous
            // build's (spec 2026-11-29, F5).
            val homeBuild = PerfTrace.homeBuildTag()?.let { tag -> "[$tag]" }.orEmpty()
            report.appendLine(
                "homeload$homeBuild: " + homeLegs.joinToString(" ") { (label, ms) ->
                    "${label.removePrefix("home.")}=${ms}ms"
                }
            )
        }
        // D1 (spec 2026-12-18, kids-rails self-heal): the latest kids leg
        // attempt, one line plus up to six bounded query lines. Absent until a
        // kids leg ran; arrangement-hidden rows are visible as hidden=6.
        if (ProfileManager.activeProfile.value?.kidsMaxAge != null) {
            com.kennyb1201.kbstream.ui.home.KidsRailDiagStore.line()?.let { kidsLine ->
                kidsLine.lineSequence().forEach { line -> report.appendLine(line) }
            }
        }
        // F1 (spec 2026-11-15, Home art): the landscape-art lookup's parts, the
        // same shape. `home.artLookup`'s 493ms average is the whole lookup from
        // the memo check to the answer; `artWait` is the semaphore queue and
        // `artFetch` is the work behind it, and `src` counts how many lookups
        // were answered from memory, from the 30-day disk row, over the network,
        // or by another card's fetch already in flight. Averages alone could not
        // say which of those the half-second was. Absent until a rail with
        // landscape art has resolved.
        val artLegs = PerfTrace.latestByPrefix("home.art")
        if (artLegs.isNotEmpty()) {
            val diskRows = com.kennyb1201.kbstream.data.tmdb.TmdbRepository
                .getInstance(context.applicationContext)
                .countJsonCacheRowsByPrefix(
                    com.kennyb1201.kbstream.ui.components.LANDSCAPE_ART_DISK_PREFIX
                )
            report.appendLine(
                "homeart: " + artLegs.joinToString(" ") { (label, ms) ->
                    "${label.removePrefix("home.art")}=${ms}ms"
                } +
                    " src mem=${PerfTrace.count("home.artSrc.mem")}" +
                    " disk=${PerfTrace.count("home.artSrc.disk")}" +
                    " net=${PerfTrace.count("home.artSrc.net")}" +
                    " shared=${PerfTrace.count("home.artSrc.shared")}" +
                    " diskWrites=${PerfTrace.count("home.artDiskWrites")}" +
                    " diskWriteFail=${PerfTrace.count("home.artDiskWriteFail")}" +
                    " diskRows=$diskRows"
            )
        }
        // The season poster's own runs, right beside the Detail state it belongs
        // to: which key re-ran the effect, what fanart and TMDB answered, whether
        // the URL was set / kept / cleared, and what the header image's request
        // did on its last draw (spec 2026-11-14, F1). One paste after a scroll-back
        // then says whether the URL went null or the image failed to redraw.
        report.begin("poster")
        SeasonPosterTrace.lines().forEach { report.appendLine("poster: $it") }
        // Episode identity per playback session and per handoff between them:
        // the bookkeeping behind "the binge offered an episode I had already
        // watched". Absent until something has played (see
        // PlaybackSessionTrace).
        report.begin("session")
        PlaybackSessionTrace.lines().forEach { report.appendLine("session: $it") }
        // The last outcome of each outbound write leg (spec C11). The outbox
        // summary above says what is QUEUED; this says whether the last attempt
        // to write it anywhere actually landed, which is the half a "my
        // scrobbles stopped" report could never be answered from.
        report.begin("tracker")
        TrackerHealth.lines().forEach { report.appendLine(it) }
        // Owed tracker removes (spec 2026-12-16, F1.6): the durable queue's
        // parked counts and its capped entries, ids only, never titles.
        com.kennyb1201.kbstream.data.trackers.PendingTrackerRemovesStore
            .statusLines(app, generatedAt)
            .forEach { report.appendLine(it) }
        // Batch H6: owed whole-title mark deliveries, same ids/counts-only shape.
        com.kennyb1201.kbstream.data.trackers.PendingTrackerMarksStore
            .statusLines(app, generatedAt)
            .forEach { report.appendLine(it) }
        // The tail of the last Trakt device-flow attempt: HTTP status, elapsed
        // seconds, code lifetime and resolved state. The release APK carries no
        // debug log and a TV has no logcat, so this is the only way a "code
        // expired" report travels with what Trakt actually answered. Status
        // and state only - never the device code, the user code or a token.
        TraktPollTrace.lines().forEach { report.appendLine(it) }
        com.kennyb1201.kbstream.data.trakt.TraktShelfDiagnostics.line()
            ?.let { report.appendLine(it) }
        com.kennyb1201.kbstream.data.simkl.SimklStatusDiagnostics.line()
            ?.let { report.appendLine(it) }
        com.kennyb1201.kbstream.data.simkl.SimklListsDiagnostics.line()
            ?.let { report.appendLine(it) }
        // Fanart art counts + the most recent landscape resolve source (counts only).
        report.appendLine(com.kennyb1201.kbstream.data.fanart.FanartArtTelemetry.line())
        report.appendLine(
            com.kennyb1201.kbstream.data.fanart.FanartArtTelemetry.landscapeCountsLine()
        )
        // Clearlogo remainder (Batch D): verdict counts, baked suppression
        // cause, and chosen logo source (en/neutral/fanart). Counts only.
        report.appendLine(com.kennyb1201.kbstream.ui.components.LandscapeArtTelemetry.line())
        // Where to Watch state: counts/region only, never title ids, URLs or keys.
        report.appendLine(
            com.kennyb1201.kbstream.data.tmdb.WatchProvidersTelemetry.line(
                AppPreferences.getWatchProvidersEnabled(app)
            )
        )
        // The trailer pipeline's PO-token layer: per context, whether the last
        // mint produced a token, whether it came from the cache, or the class of
        // what went wrong, plus whether the last resolve's URLs carried `pot`.
        // This is how a BotGuard change (which breaks the layer silently by
        // design) becomes visible in one field capture. Never the token itself.
        PoTokenTrace.lines().forEach { report.appendLine(it) }
        // What the taste signals' outbound half last did: what is queued per
        // tracker and the last submission failure each leg hit. Silent while
        // nothing has been queued, nothing has failed and both legs are open,
        // so a clean report stays as short as it was - and named when a leg is
        // closed, because "my ratings never reach Simkl" is exactly the report
        // this line exists to answer (see TasteRatingSubmission.statusLines).
        TasteRatingSubmission.statusLines(app).forEach { report.appendLine(it) }
        // Simkl's history-write half (spec 2026-11-20, F3), which the taste line
        // cannot see: the PLAYBACK park the completion writes are held behind
        // (only the ratings park printed before) and how many completions are
        // waiting on it. The field paste that prompted this had six
        // `completion leg failed` lines and no way to tell a spent quota from a
        // broken write.
        // The park/queue block is header too (spec 2026-12-01): the read-park
        // line is what says when the app is usable again, and a trimmed paste
        // without it would answer the wrong question.
        report.begin("parks", protected = true)
        report.appendLine(
            com.kennyb1201.kbstream.data.simkl.SimklCompletionSubmission.statusLine(app)
        )
        // ...and the READ park, which had no line at all (F1, spec 2026-12-01).
        // On 2026-11-30 the playback line's 23:59 expiry was handed out as the
        // time the counts would recover - but the counts read the READ leg, a
        // different park on a different clock, and nothing in a paste could show
        // it. The two parks are independent on purpose: if these lines disagree
        // about when the app is usable, that is true information.
        report.appendLine(
            com.kennyb1201.kbstream.data.simkl.SimklReadParkLine.format(
                untilMs = readParkUntilMs,
                limitName = readParkLimitName,
                nowMs = generatedAt,
                // Why the all-shows read last failed, when it did: the marker
                // sets are built from that one response, and a paste that says
                // `library=16` without saying what the sixteen got back cannot
                // tell a timeout from a 5xx (2026-12-03).
                libraryError =
                    com.kennyb1201.kbstream.data.simkl.SimklRepository.libraryReadErrorOrNull(),
                // ...and whether the library leg was allowed to read at all: a
                // refused leg makes no request, so neither the leg counts nor
                // the error can show it (2026-12-03).
                libraryBudget =
                    com.kennyb1201.kbstream.data.simkl.SimklDailyBudget
                        .libraryCeilingLine(generatedAt)
            )
        )
        // The two legs that had no completion queue before the G10 audit (spec
        // 2026-11-29): their park and their depth on the same paste, so a
        // completion that is waiting "Trakt queue depth 1" instead of silently
        // missing is answerable from a paste. Empty queues print depth 0, which
        // is the field sanity check's "no queue entry" answer.
        report.appendLine(
            com.kennyb1201.kbstream.data.trakt.TraktCompletionQueue.statusLine(app)
        )
        report.appendLine(
            com.kennyb1201.kbstream.data.mdblist.MdbListCompletionQueue.statusLine(app)
        )
        // The thumbs' favorites queue (spec 2026-11-29, audit G11): a queued
        // favorite is invisible everywhere else by design - the thumb paints the
        // local signal, pending or not - so this line is the only place a capture
        // can tell "nothing queued" from "a write is waiting on a park" from
        // "the leg gave up five attempts ago, and why".
        report.appendLine(
            com.kennyb1201.kbstream.data.bingecat.BingeCatFavoritesQueue.statusLine(app)
        )
        // Where the time goes: startup + per-service HTTP + home refresh, with
        // the slowest samples named. Empty on a session that recorded nothing.
        report.begin("perf")
        PerfTrace.summary().takeIf { it.isNotEmpty() }?.let { perf ->
            perf.lineSequence().forEach { report.appendLine(it) }
        }
        PerfTrace.mainLooperLine()?.let { report.appendLine(it) }
        // What the scroll itself cost, per surface, for its most recent gesture:
        // frame deltas p50/p95/max and how many frames missed 16 ms and 33 ms.
        // Empty until something scrolls, so a short report stays as short as it
        // was - and named by surface, because a screen that stutters is the one
        // question a session-wide average cannot answer.
        report.begin("frames")
        UiFrameTrace.lines().forEach { report.appendLine(it) }
        // What a PRESS costs, which the frame lines cannot say: the wait from the
        // key event to the next drawn frame, one sample per press, every screen
        // measured by the same code. A frame line reports work per frame (Home
        // showed 5ms of it); this reports the response the viewer actually feels,
        // so "taps feel laggy" has a number that either agrees or does not.
        report.begin("input")
        InputLatency.line()?.let { report.appendLine(it) }
        // Round 2 D1: one line per named surface ring, so Home/Detail/Guide/
        // Settings each answer with their own samples.
        InputLatency.surfaceLines().forEach { report.appendLine(it) }
        // Round 2 D1: snap vs tween rail landing latency, measured at the one
        // landing helper every rail row uses.
        RailLandingTrace.line()?.let { report.appendLine(it) }
        // What the hero switch cost, which nothing else can say: from focus stop to
        // the new backdrop on screen, split into a warm hit and a cold decode. The
        // 2026-12-10 report was "the hero takes forever to switch", and every
        // existing line measured a clock or a decode, not that wait.
        //
        // `missed=` is the number of settles SUPERSEDED before their art painted -
        // a D-pad pause shorter than the resolve, never an error card - and
        // `resolveP50`/`readyP50`/`drawP50` split the switch by stage, so the next
        // paste names the stage that owns a slow one (2026-12-11).
        report.begin("hero")
        HeroSwitchTrace.lines().forEach { report.appendLine(it) }
        // What the Detail page's season-row reveal decided, per ask: the neighbour
        // row's key, the branch that fired (fit / dont-fit-neighbour /
        // settled-zero / unmeasured) and the delta applied. Empty until a row
        // asks, so a short paste stays short - and the reason the next report of a
        // cut row can be answered from the field instead of from source.
        report.begin("reveal")
        SeasonRowRevealTrace.lines().forEach { report.appendLine(it) }
        // Batch I6: counts-only Continue Watching / History field lines. No
        // titles, episodes or raw ids reach these lines.
        report.begin("history")
        safe("history") {
            CwHistoryDiagnostics.refreshHistoryRowCount(app)
            CwHistoryDiagnostics.lines(app).forEach { report.appendLine(it) }
        }
        report.begin("errors")
        safe("errors") {
            appendRecentErrors(report)
        }

        val text = report.toString()
        // Mirror to logcat in chunks (a single log line is capped at ~4KB).
        // Unchanged by the copy spec: logcat is written on every press whatever
        // the clipboard does.
        text.trimEnd().chunked(LOGCAT_CHUNK).forEach { Log.i(LOGCAT_TAG, it) }
        return Report(text, generatedAt, report.sections())
    }

    /**
     * Copies [report] and says whether it worked, instead of pretending it did.
     *
     * The warning stays exactly where it was - logcat is still how the failure
     * gets investigated - but the outcome now travels back to the caller, so the
     * row can tell the truth.
     */
    fun copyToClipboard(context: Context, report: String): CopyResult =
        runCatching {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText("KBStream diagnostics", report)
            // H4: diagnostics carry build/device detail, so mark the clip
            // sensitive where the platform understands the extra.
            runCatching {
                clip.description.extras = android.os.PersistableBundle().apply {
                    putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                }
            }
            clipboard.setPrimaryClip(clip)
        }.fold(
            onSuccess = { CopyResult.Copied },
            onFailure = { error ->
                Log.w(LOGCAT_TAG, "clipboard copy failed: ${error.message}")
                CopyResult.Failed(error.message ?: error.javaClass.simpleName)
            }
        )

    /**
     * Writes the report to the app's own files dir (no permission, survives a
     * force-stop) and returns the file to name. Null when the write failed.
     */
    internal fun saveReport(context: Context, report: Report): File? =
        DiagnosticsCapture.save(
            dir = File(context.filesDir, DiagnosticsCapture.DIR_NAME),
            text = report.text,
            at = report.generatedAt
        )

    /**
     * One press of COPY DIAGNOSTICS: build, save, copy, and the line to show.
     *
     * Both Settings pages go through here so neither can drift back to a status
     * that claims a copy it did not make. A `build()` failure still throws, and
     * the caller's existing `failed: <reason>` path handles it.
     *
     * The clipboard takes a BOUNDED rendering (spec 2026-12-01): Android's
     * Binder buffer is ~1 MB, and a 1.5 MB report made every press fail with
     * `TransactionTooLargeException`. The file still gets [Report.text] - the
     * complete report - so the marker a trimmed copy carries names a file that
     * really holds what the paste does not. The file is saved FIRST for that
     * reason: the clipboard rendering needs its name.
     */
    suspend fun press(context: Context): String = withContext(Dispatchers.IO) {
        val report = build(context)
        // Always, not only on failure: the file is the copy that cannot go
        // stale behind a clipboard that quietly stopped updating.
        val file = saveReport(context, report)
        // Named, not `build`: that is the report builder's own name.
        val buildLabel = BuildConfig.VERSION_NAME
        val clipped = DiagnosticsClipboard.clip(report.sections, file?.name)
        val outcome = withContext(Dispatchers.Main) {
            copyToClipboard(context, clipped.text)
        }
        when (outcome) {
            is CopyResult.Copied ->
                if (clipped.trimmed) {
                    DiagnosticsCapture.trimmedStatus(
                        clipboardKb = clipped.trimmedKb,
                        at = report.generatedAt,
                        build = buildLabel,
                        file = file
                    )
                } else {
                    DiagnosticsCapture.copiedStatus(report.generatedAt, buildLabel)
                }
            is CopyResult.Failed ->
                DiagnosticsCapture.failedStatus(outcome.reason, report.generatedAt, buildLabel, file)
        }
    }

    private fun deviceLine(context: Context): String {
        val memory = runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            Triple(info.lowMemory, info.totalMem, am.memoryClass)
        }.getOrNull()
        val lowRam = memory?.first?.toString() ?: "?"
        val totalGb = memory?.second?.let { "%.1f".format(it / 1_073_741_824.0) } ?: "?"
        val heapMb = memory?.third ?: -1
        val fireTv = Build.MANUFACTURER.equals("Amazon", ignoreCase = true)
        return "device: ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} " +
            "(SDK ${Build.VERSION.SDK_INT}) · fireTV=$fireTv · abi=" +
            "${Build.SUPPORTED_ABIS.firstOrNull() ?: "?"} · lowRam=$lowRam · totalMem=${totalGb}GB · heap=${heapMb}MB"
    }

    /**
     * What the process is holding, in both places it can run out.
     *
     * The launch that prompted the memory work died with the Java heap pinned
     * at its growth limit, and until now no line in this report showed the heap
     * at all — Runtime was only ever consulted inside the player, for its own
     * buffer budget. Bitmap pixels live in native memory on API 26+, so the
     * native figure is the other half of the same question.
     *
     * The cache figures come from the caches themselves. MemoryPressure holds
     * owners weakly and reports only the live ones, so this reads what exists
     * rather than constructing a repository in order to measure it — and a cap
     * printed beside its size is what separates a working bound from one that is
     * never actually reached.
     */
    private fun memoryLine(): String {
        val runtime = Runtime.getRuntime()
        val usedMb = (runtime.totalMemory() - runtime.freeMemory()) / 1_048_576
        val maxMb = runtime.maxMemory() / 1_048_576
        val percent = if (maxMb > 0L) usedMb * 100 / maxMb else 0L
        // -1 when the runtime will not report it; never worth failing a dump over.
        val nativeMb = runCatching { Debug.getNativeHeapAllocatedSize() / 1_048_576 }
            .getOrDefault(-1L)
        val caches = MemoryPressure.cacheStatsLines()
        return buildString {
            append("memory: java=$usedMb/${maxMb}MB ($percent%) native=${nativeMb}MB")
            append(" cacheOwners=${caches.size}")
            // Whether the release paths actually ran. A cap printed beside its
            // size says a cache is bounded; this says the app gave memory back
            // when it got tight, which is the other half and the one the
            // device is the only place to observe (see MemoryPressure).
            MemoryPressure.releaseStatsLine()?.let { append(" ").append(it) }
            if (caches.isNotEmpty()) {
                appendLine()
                append("  caches: ")
                append(caches.joinToString(" · "))
            }
        }
    }

    /**
     * The display the UI is drawing into, and the panel it is drawing for.
     *
     * Two numbers, deliberately apart. `ui` is the app's own configuration in
     * pixels: what Compose lays out and what every glow, scrim and upscaled
     * bitmap has to fill. `panel` is the display mode the TV is in. On a 4K
     * output they differ from a 1080p one by four times the pixels, which is
     * the fill-rate half of the scrolling problem (spec 2026-11-14, cause 3) -
     * and it is a fact about THIS session, not about the model of TV.
     */
    private fun displayLine(context: Context): String {
        val ui = context.resources.displayMetrics
        val mode = runCatching {
            val manager = context.getSystemService(Context.DISPLAY_SERVICE)
                as? android.hardware.display.DisplayManager
            manager?.getDisplay(android.view.Display.DEFAULT_DISPLAY)?.mode
        }.getOrNull()
        val panel = mode?.let {
            "${it.physicalWidth}x${it.physicalHeight}@${String.format("%.1f", it.refreshRate)}Hz"
        } ?: "?"
        return "display: ui=${ui.widthPixels}x${ui.heightPixels} " +
            "density=${String.format("%.2f", ui.density)} panel=$panel"
    }

    /**
     * The decoded-bitmap cache against its cap, and WHAT it is holding, read
     * from the live loader.
     *
     * A cap printed beside its size is the only way to tell a cache that is
     * doing its job from one the trim path kept emptying (see [ImageLoadTrace]
     * for the decode side of the same question). The composition is the other
     * half (diagnostics, 2026-11-19): `47MB of 48MB` cannot say whether those
     * bytes are the rail on screen or hero-size backdrops the walk already
     * left, and on the build-386 walk that was the open question - 113 hero
     * warms at ~3.5MB each through a 48MB cache fills it with art no draw will
     * read. [ImageCacheComposition] buckets the entries by their own pixel
     * width, so the line is measured rather than inferred from insert counts.
     *
     * Enumerating is not free of side effects, so they are named: Coil's `get`
     * refreshes an entry's LRU position (a report taken mid-walk makes the
     * probed order the next eviction order) and drops unshareable values
     * (animated art) as it returns them. Both are acceptable for a deliberate
     * report and neither changes what the cache holds in any lasting way;
     * inferring the composition was the alternative, and that is what this
     * replaces.
     *
     * Null when the loader has not been built yet, which keeps a cold report as
     * short as it was.
     */
    private fun imageCacheLine(context: Context): String? = runCatching {
        val cache = coil3.SingletonImageLoader.get(context.applicationContext)
            .memoryCache ?: return@runCatching null
        val samples = cache.keys.mapNotNull { key ->
            val image = cache[key]?.image ?: return@mapNotNull null
            ImageCacheComposition.Sample(
                widthPx = image.width,
                sizeBytes = image.size
            )
        }
        // `size` is read AFTER the walk, so the total and the buckets describe
        // the same cache even if probing dropped an unshareable entry.
        ImageCacheComposition.line(
            ImageCacheComposition.read(
                totalBytes = cache.size,
                maxBytes = cache.maxSize,
                samples = samples
            )
        )
    }.getOrNull()

    /**
     * The launch phase by phase, in the order they happen.
     *
     * Printed ahead of the perf summary because that summary ranks by total time
     * and keeps only the top six, while each launch phase is recorded about once
     * — so the slow launch these exist to explain is exactly when they would be
     * crowded out. Null when no phase has been recorded (a process that never
     * re-created its activity).
     */
    private fun startupLine(): String? {
        // From the PIN, not the ring (spec 2026-11-15). The ring holds 400
        // samples and a cold start overflows it before Settings can open - the
        // 323 paste carries `perf: samples=400` and no startup line at all - so
        // reading the phases from the ring meant the report lost them exactly on
        // the launches worth reporting. The ring is still the fallback for the
        // one case the pin cannot cover: a report taken before any phase has
        // run, where an absent line is the truth.
        val pinned = PerfTrace.pinnedStartup()
        val phases = if (pinned.isNotEmpty()) pinned else PerfTrace.latestByPrefix("startup.")
        if (phases.isEmpty()) return null
        val breakdown = phases.joinToString(" ") { (label, ms) ->
            "${label.removePrefix("startup.")}=${ms}ms"
        }
        return "startup: $breakdown"
    }

    /**
     * What the last search run cost, leg by leg (spec 2026-11-15, search
     * speedup F1).
     *
     * Search had no measurement at all, so "search feels slow" could only be
     * blamed on a guess: the debounce, the six TMDB waves, the add-on probes and
     * the merge are four different costs with four different fixes. The titles
     * leg is submit → built-in rails on screen (debounce + slowest TMDB wave +
     * merge, which is why the waves are printed apart), the add-on leg is submit
     * → the add-on rails, and `debounce` is printed as a constant so a slow
     * figure can be attributed rather than assumed. `cached` says the repeat was
     * answered without firing a wave at all.
     *
     * Since the 2026-11-17 add-on timeout spec (F4) the line also carries
     * `addons=` — each add-on's own time, slowest first, with a `*` on one whose
     * request the 8s cap cut, and `timeouts=`. The wave is parallel, so a 31s
     * total is the slowest single request and cannot name its owner without
     * this breakdown.
     *
     * Absent until something has been searched this session.
     */
    private fun searchLine(): String? {
        val facts = SearchRunTrace.facts() ?: return null
        fun ms(value: Long): String = if (value >= 0L) "${value}ms" else "\u2014"
        return buildString {
            append("search: titles=").append(ms(facts.titlesMs))
            append(" addon=").append(ms(facts.addonMs))
            append(" debounce=").append(facts.debounceMs).append("ms")
            append(" merge=addon-parallel")
            if (facts.legs.isNotEmpty()) {
                append(" legs=").append(
                    facts.legs.joinToString(",") { (name, legMs) -> "$name:${legMs}ms" }
                )
            }
            if (facts.titlesCount >= 0) append(" titles-count=").append(facts.titlesCount)
            if (facts.addonGroups >= 0) append(" addon-groups=").append(facts.addonGroups)
            searchAddonBreakdown(facts.addonTimings)?.let { append(" ").append(it) }
            append(" cached=").append(if (facts.cached) "yes" else "no")
        }
    }

    /**
     * What the last playback session cost.
     *
     * "It plays for a second, buffers for a couple, then plays fine" is a
     * symptom with several possible owners — a source that fills slower than
     * realtime for its first seconds, a decoder taking its time on the first
     * frame, or the player being rebuilt underneath the viewer — and the player
     * already measures every one of them into logcat under `PLAYER_PERF`, which
     * is not reachable from a TV remote. Printed here so the same figures travel
     * with the rest of the report: `source→ready` is the fill needed before
     * playback can start at all, `ready→firstFrame` the decoder's own first
     * paint, `zap→ready` the same fill measured from the channel change instead
     * (a light zap never rebuilds the player, so without that leg a slow zap and
     * a slow decoder cannot be told apart), `stalls` the buffering episodes
     * AFTER playback began (with the worst one), and `rebuilds` whether the
     * player was torn down and rebuilt mid-session, which discards the buffer
     * whatever it held.
     *
     * Null on a session that never played anything, so a Home-only report stays
     * as short as it was.
     */
    private fun playbackHeapLine(context: Context): String? = runCatching {
        PlaybackHeapTrace.line(context)
    }.getOrNull()

    private fun playbackLine(): String? {
        val ready = PerfTrace.latestByPrefix("playback.source_ready").firstOrNull()?.second
        val firstFrame = PerfTrace.latestByPrefix("playback.first_frame").firstOrNull()?.second
        val zapReady = PerfTrace.latestByPrefix("playback.zap_ready").firstOrNull()?.second
        val zapNeverReady = PerfTrace.latestByPrefix("playback.zap_never_ready").firstOrNull()?.second
        val stalls = PerfTrace.count("playback.stall")
        val stallsMicro = PerfTrace.count("playback.stall_micro")
        val stallsReal = PerfTrace.count("playback.stall_real")
        val trimsPlaying = PerfTrace.count("playback.trim_playing")
        val rebuilds = PerfTrace.count("playback.rebuild")
        // Live zaps whose channel the guide prefetch had warmed, over all zaps
        // (see LiveChannelPrefetch). `warm` counts the 1s; the total counts
        // every zap that recorded one.
        val zapWarm = PerfTrace.sumMs("live.prefetch_warm")
        val zapCount = PerfTrace.count("live.prefetch_warm")
        // B2: count every terminal prefetch decision so warm=0/15 names whether
        // focus never fired, the lease gate skipped it, or the request missed.
        val prefetchReasons =
            com.kennyb1201.kbstream.ui.player.LiveChannelPrefetchDiagnostics.line()
        val prefetchHasData =
            com.kennyb1201.kbstream.ui.player.LiveChannelPrefetchDiagnostics.hasData()
        // The play-to-player leg and the session's own facts (spec 2026-11-15,
        // Play-to-first-frame F1): read from the trace rather than the ring, so
        // a long session cannot evict the launch this line is describing.
        val session = com.kennyb1201.kbstream.data.player.PlaybackSessionTrace.facts()
        if (ready == null && firstFrame == null && zapReady == null &&
            zapNeverReady == null && stalls == 0 && stallsMicro == 0 && stallsReal == 0 &&
            trimsPlaying == 0 && rebuilds == 0 && zapCount == 0 &&
            !prefetchHasData && session == null
        ) {
            return null
        }
        return buildString {
            append("playback: source→ready=").append(ready?.let { "${it}ms" } ?: "—")
            append(" ready→firstFrame=").append(firstFrame?.let { "${it}ms" } ?: "—")
            // Only a zap records this; a VOD session has nothing to show.
            if (zapReady != null) append(" zap→ready=").append(zapReady).append("ms")
            if (zapNeverReady != null) {
                append(" zap-never-ready=").append(zapNeverReady).append("ms")
            }
            append(" stalls=").append(stalls)
            if (stalls > 0) {
                append("/").append(PerfTrace.maxMs("playback.stall")).append("ms worst")
            }
            append(" stalls-micro=").append(stallsMicro)
            append(" stalls-real=").append(stallsReal)
            append(" trims-playing=").append(trimsPlaying)
            append(" rebuilds=").append(rebuilds)
            if (zapCount > 0) append(" zaps-warm=").append(zapWarm).append("/").append(zapCount)
            if (prefetchHasData) {
                append(" prefetch-warm[").append(prefetchReasons).append("]")
            }
            // Everything above starts at player creation, so it is the SECOND
            // half of the wait. This is the first: the press, the probes, the
            // TorBox mint, the "Finding sources" splash. A dash means the
            // launch had no press to measure from (a handoff, a zap, a
            // download), not that the leg was skipped silently.
            append(" resolve=").append(
                session?.resolveMs?.takeIf { it >= 0L }?.let { "${it}ms" }
                    ?: PerfTrace.latestByPrefix("playback.resolve").firstOrNull()
                        ?.second?.let { "${it}ms" }
                    ?: "\u2014"
            )
            // Which engine and which kind of link produced those figures: the
            // split is instrumented on the ExoPlayer engine only, and a debrid
            // CDN and a hoster link fail differently, so a line without these
            // invites the wrong diagnosis.
            session?.let { facts ->
                append(" engine=").append(facts.engine)
                append(" src=").append(facts.kind)
                if (facts.engine != "exo" && ready == null && firstFrame == null) {
                    append(" split=exo-only")
                }
            }
        }
    }

    /**
     * What the last sports-hub matching pass cost, stage by stage.
     *
     * `resolveMatches` is the one place in the app that can take the better part
     * of a minute (a paged lineup read, a guide index over five figures of
     * channels, an indexed EPG search, then the honest per-card matching), and
     * the four stages are what says WHICH of them did it. The labels are the
     * PerfTrace sample names `resolveMatches` records - the report's only source
     * for the breakdown.
     *
     * `channels` is the lineup read - the one stage that cannot be made cheaper,
     * since it reads every channel of every playlist - and `guide_index` is ~0
     * on every pass after the first, because the index is cached for the
     * ViewModel's life. The three counts say what the stages had to work with,
     * which is the difference between a slow pass and a big one: twelve cards
     * that took 40s is a machine problem, and 4000 programs is a guide problem.
     *
     * Counts and timings only - never a channel name, a team or a game title - so
     * nothing here can carry the viewer's lineup or their city into a report
     * that gets pasted into a chat. Null until the hub has actually run a pass
     * (an empty slate returns before any of this is recorded), so a report from
     * a session that never opened Sports keeps the length it had.
     *
     * `EPG FAILED` is the one exception to "counts and timings": the guide stage
     * failing used to read exactly like a slate no guide row names ("0
     * programs"), and the two want opposite fixes - one is a retry, the other is
     * a guide that does not carry the game (2026-12-01, audit finding 4). It is
     * appended only for a pass whose guide stage threw, and the count it reads
     * is recorded every pass, so a recovered pass drops the note again.
     *
     * `N UNDATED FINAL KEPT` is the other note, and it is deliberately unlike the
     * stage lines: it is the count of finals the feed could not date, which the
     * window keeps instead of aging out as ~56 years old (audit finding 11,
     * 2026-12-01). It appears only when the last section pass kept at least one,
     * so a clean slate reads exactly as it always did - the "sports: 0 cards"
     * noise rule still holds - and a number above zero is the only trace such a
     * final leaves, since the drop it escaped is silent by design.
     */
    internal fun sportsLine(): String? {
        val stages = PerfTrace.latestByPrefix(SPORTS_PREFIX).toMap()
        if (stages.isEmpty()) return null
        fun count(label: String): Long = stages[label] ?: 0L
        fun ms(label: String): String = stages[label]?.let { "${it}ms" } ?: "\u2014"
        return buildString {
            append("sports: ")
            append(count("sports.match.cards")).append(" cards, ")
            append(count("sports.match.matched")).append(" matched, ")
            append(count("sports.match.programs")).append(" programs, ")
            append("channels ").append(ms("sports.match.channels")).append(", ")
            append("guide_index ").append(ms("sports.match.guide_index")).append(", ")
            append("channel_index ").append(ms("sports.match.channel_index")).append(", ")
            append("epg_query ").append(ms("sports.match.epg_query")).append(", ")
            append("match_loop ").append(ms("sports.match.match_loop")).append(", ")
            append("visible ").append(ms("sports.match.visible")).append(", ")
            append("first_section ").append(ms("sports.match.first_section")).append(", ")
            append("prewarm ").append(count("sports.match.prewarm")).append(", ")
            append("seed ").append(count("sports.match.seed")).append(", ")
            append("visible_flips ").append(count("sports.match.visible_flips")).append(", ")
            append("seed_flips ").append(count("sports.match.seed_flips")).append(", ")
            append("live ").append(count("sports.live.count")).append(", ")
            append("favorites ").append(count("sports.favorites.count")).append(", ")
            append("epg_parallel ").append(count("sports.match.epg_parallel"))
            // Batch A6: FTS/LIKE split, budget and deadline facts, appended only
            // when an EPG batch actually ran so the base line is unchanged.
            val ftsCalls = count("sports.match.epg_fts_calls")
            val likeCalls = count("sports.match.epg_like_calls")
            if (ftsCalls + likeCalls > 0) {
                append(", epg_fts ").append(ftsCalls).append("/")
                    .append(ms("sports.match.epg_fts_ms"))
                append(" (").append(count("sports.match.epg_fts_hits")).append(" hit, ")
                    .append(count("sports.match.epg_fts_empty")).append(" empty)")
                append(", epg_like ").append(likeCalls).append("/")
                    .append(ms("sports.match.epg_like_ms"))
                append(" (").append(count("sports.match.epg_like_hits")).append(" hit, ")
                    .append(count("sports.match.epg_like_empty")).append(" empty)")
                append(", epg_memo ").append(count("sports.match.epg_memo"))
                append(", epg_slowest ").append(count("sports.match.epg_slowest_ms"))
                    .append("ms ")
                    .append(
                        if (count("sports.match.epg_slowest_stage_like") > 0) "like" else "fts"
                    )
                append(", pass_id ").append(count("sports.match.pass_id"))
                if (count("sports.match.epg_budget_exhausted") > 0) {
                    append(" \u2014 LIKE BUDGET EXHAUSTED")
                }
                if (count("sports.match.epg_deadline") > 0) {
                    append(" \u2014 EPG DEADLINE PARTIAL")
                }
            }
            if (stages.containsKey("sports.match.subset_visible")) {
                append(", subset_wall ").append(ms("sports.match.subset_visible"))
                append(", subset_pass_id ").append(count("sports.match.subset_pass_id"))
            }
            if (count("sports.match.epg_failed") > 0) {
                append(" \u2014 EPG FAILED, tier 2/3 only")
            }
            if (count("sports.match.undated_final") > 0) {
                append(" \u2014 ").append(count("sports.match.undated_final"))
                    .append(" UNDATED FINAL KEPT")
            }
        }
    }

    /**
     * How the landscape cards' artwork lookups went, or null when there were
     * none (the toggle is off by default, and a build that needs no artwork
     * records nothing).
     *
     * `empty` is the count that matters on this box: the repository refuses to
     * cache a miss, so each of those is a title TMDB has no artwork for, and
     * without the build's memo every extra rail carrying it was another round
     * trip. `reused` is what that memo served instead.
     */
    private fun artLine(): String? {
        val lookups = PerfTrace.count("home.artLookup")
        val reused = PerfTrace.count("home.artReuse")
        if (lookups == 0 && reused == 0) return null
        return buildString {
            append("art: lookups=").append(lookups)
            append(" empty=").append(PerfTrace.count("home.artEmpty"))
            append(" reused=").append(reused)
            if (lookups > 0) {
                append(" slowest=").append(PerfTrace.maxMs("home.artLookup")).append("ms")
            }
        }
    }

    /**
     * The hero's last few artwork resolves: the id it asked about, the media
     * type, whether a logo came back, and which layer answered.
     *
     * The `art:` line above counts rail-artwork lookups; this one is about the
     * CLEARLOGO, which has its own cache and its own failure mode - an entry
     * written from a resolve that found no logo used to stand for thirty days.
     * A "this show's logo never appears" report now names the tmdbId and says
     * whether the answer came from memory, disk or the network, which is the
     * difference between a wrong id, a stale cache and a title TMDB genuinely
     * has no English wordmark for (see [HeroArtTrace]).
     */
    private fun heroArtLine(): String? {
        val lines = HeroArtTrace.lines()
        if (lines.isEmpty()) return null
        return "heroart: " + lines.joinToString(" · ")
    }

    /**
     * What the hero's clear-logo draws did - see [HeroLogoTrace].
     *
     * A separate block from `heroart:` on purpose: resolve and draw are two
     * different requests, and a report needs to show them disagreeing (the
     * resolve found a logo, the draw never painted) without either overwriting
     * the other.
     */
    private fun heroLogoLine(): String? {
        val lines = HeroLogoTrace.lines()
        if (lines.isEmpty()) return null
        return "herologo: " + lines.joinToString(" · ")
    }

    private fun accountLine(context: Context): String {
        val state = SupabaseSync.authState.value
        val description = when (state) {
            // Masked: this block is designed to be pasted into a public issue,
            // and the address identifies the user's account. The domain stays
            // so a report can still tell which provider is affected.
            is SupabaseSync.AuthState.SignedIn -> Redaction.email(state.email)
            is SupabaseSync.AuthState.Restoring -> "restoring"
            is SupabaseSync.AuthState.SigningIn -> "signing in"
            is SupabaseSync.AuthState.Confirmation -> "confirmation pending"
            is SupabaseSync.AuthState.Error -> "error: ${Redaction.text(state.message)}"
            else -> "signed out"
        }
        val syncPhase = SupabaseSync.signedInSyncPhase.value?.name?.lowercase() ?: "none"
        val onboarding = if (
            com.kennyb1201.kbstream.ui.onboarding.OnboardingPrefs.isComplete(context)
        ) "complete" else "pending"
        val notifAsked = AppPreferences.getNotificationPermissionAsked(context)
        val crashEnabled = CrashReportPrefs.enabled(context)
        return "account: $description · syncEnabled=${SupabaseSync.syncEnabled.value} · " +
            "isSyncing=${SupabaseSync.isSyncing.value} · syncPhase=$syncPhase · " +
            "onboarding=$onboarding · notifAsked=$notifAsked · crashReports=$crashEnabled"
    }

    private fun profileLine(): String {
        // H3: one profiles: line with counts and set/unset states only - never
        // profile names, PIN values or hashes.
        val profiles = ProfileManager.profiles.value
        val active = ProfileManager.activeProfile.value
        fun kindOf(p: ProfileManager.Profile?): String {
            if (p == null) return "none"
            val kinds = buildList {
                if (p.kidsMaxAge != null) add("kids")
                if (p.guest) add("guest")
                if (isEmpty()) add("adult")
            }
            return kinds.joinToString("+")
        }
        val states = profiles.mapIndexed { index, p ->
            val pin = if (ProfileManager.hasPin(p)) "set" else "unset"
            "profile/${index + 1}=${kindOf(p)}(pin=$pin)"
        }.joinToString(",")
        val activeLabel = if (active == null) {
            "none"
        } else {
            "${profileLabel(profiles, active.id)}(${kindOf(active)})"
        }
        val parent = if (com.kennyb1201.kbstream.data.sync.KidsTimeGuard.hasParentPin()) {
            "set"
        } else {
            "unset"
        }
        return "profiles: count=${profiles.size} · active=$activeLabel · " +
            "states=${states.ifEmpty { "none" }} · parentPin=$parent · " +
            "load=${ProfileManager.loadState.value.name.lowercase()} · " +
            "lastSyncApply=${ProfileManager.lastSyncApplyResult}"
    }

    /** Batch H: per-profile avatar presence and decode outcomes (no URLs/data). */
    private fun avatarLine(): String {
        val profiles = ProfileManager.profiles.value
        val states = profiles.mapIndexed { index, p ->
            val kind = when {
                !p.customAvatarUrl.isNullOrBlank() ->
                    "url(len=${p.customAvatarUrl.length})"
                !p.avatarData.isNullOrBlank() ->
                    "data(len=${p.avatarData.length})"
                else -> "none"
            }
            "profile/${index + 1}=$kind"
        }.joinToString(",")
        val present = profiles.count {
            !it.customAvatarUrl.isNullOrBlank() || !it.avatarData.isNullOrBlank()
        }
        return "avatars: profiles=${profiles.size} custom=$present none=${profiles.size - present} " +
            "${states.ifEmpty { "none" }} · ${AvatarRenderDiagnostics.line()}"
    }

    /**
     * Non-identifying label for a profile: `profile/1`, ordered as stored.
     * Profile names are usually a real person's name, and this block is meant
     * to be pasted into a public issue, so the name never appears here. The id
     * itself is a random UUID and identifies nothing, so it stays for log
     * correlation.
     */
    private fun profileLabel(profiles: List<ProfileManager.Profile>, id: String?): String {
        if (id == null) return "none"
        val index = profiles.indexOfFirst { it.id == id }
        return if (index >= 0) "profile/${index + 1}" else "unknown"
    }

    private fun cleanupLine(context: Context): String =
        "cleanup: ${SupabaseSync.poisonSweepStatus(context)}"

    private fun syncLine(context: Context): String {
        val outbox = SupabaseSync.pendingOutboxSummary(MAX_OUTBOX_ROWS)
        return buildString {
            append("sync: lastPull=${absoluteOrNever(SupabaseSync.lastPullAtMs.value)} ")
            // Durable as well as in-memory (2026-12-13): a fresh process used to
            // print `lastPush=never` about a device that pushes every minute.
            append("lastPush=${absoluteOrNever(SupabaseSync.lastPushLandedAtMs(context))} ")
            append("pending=${SupabaseSync.pendingOutboxCount.value} ")
            append("realtime=${SupabaseSync.realtimeStatus.value}/${SupabaseSync.realtimeChannelCount.value}ch")
            // F1 (spec 2026-12-11): whether the move to server-stamped
            // `updated_at` has cleared this device's pull watermarks once, and
            // who stamps the column. A paste can then tell a repaired install
            // from one still pulling against device clocks.
            appendLine()
            append(SupabaseSync.watermarkDiagnostic(context))
            // The automatic push's two halves, on their own lines under the same
            // section (spec 2026-11-14, F3). `lastPush=never pending=0` could not
            // say which half was dead; these two can. Both read from the sync
            // layer's durable prefs, so a force-stop + reopen still answers.
            appendLine()
            append("sync backfill: ").append(SupabaseSync.backfillDiagnostics(context))
            appendLine()
            append("sync flush loop: ").append(SupabaseSync.flushLoopDiagnostics(context))
            // F1 (spec 2026-12-08): one pending definition, split into the rows
            // that can still be sent and the ones parked. `pending=0` beside a
            // flush set of one row was the contradiction this settles.
            appendLine()
            append(SupabaseSync.pendingOutboxLine())
            appendLine()
            append(SupabaseSync.playbackHoldDiagnosticsLine())
            // F1 (release blocker spec 2026-12-11): whether the account's
            // SECRET blobs have converged on ciphertext. `plain` must reach 0
            // before release; `ring` says whether this device could read them
            // at all, which is what separates a converged account from one
            // whose only device is locked.
            appendLine()
            append(
                com.kennyb1201.kbstream.data.sync.secret.syncSecretsLine(
                    counts = com.kennyb1201.kbstream.data.sync.secret.SyncSecretTrace.counts(),
                    ringState = com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing.stateWord(),
                    skippedLocked = com.kennyb1201.kbstream.data.sync.secret.SyncSecretTrace.lockedSkipCount(),
                    restoreOutcome = com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing
                        .restoreOutcomeWord(),
                    restoreRetries = com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing
                        .restoreRetryCount(),
                    persistFailed = com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing
                        .persistFailed(),
                    ringStore = com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing
                        .storePresenceWord(context),
                    ringStoreMode = com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing
                        .storeModeWord(),
                    ringPersist = com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing
                        .persistWord(),
                    promptSignedIn = SupabaseSync.authState.value is
                        SupabaseSync.AuthState.SignedIn,
                    promptSettled = com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing
                        .restoreSettled,
                    promptProfiles = ProfileManager.profiles.value.size,
                    promptSkipped = com.kennyb1201.kbstream.data.sync.secret.SyncSecretTrace
                        .lockedSkipCount(),
                    promptDismissed = com.kennyb1201.kbstream.ui.sync.SyncRingPromptTrace
                        .dismissed,
                    promptHeld = com.kennyb1201.kbstream.ui.sync.LaunchDialogGate.heldAtOrAbove(
                        priority = com.kennyb1201.kbstream.ui.sync.LaunchDialogGate.Priority.SYNC_KEYS,
                        except = com.kennyb1201.kbstream.ui.sync.LaunchDialogGate.Request.SYNC_UNLOCK
                    ),
                    promptPostAuth = SupabaseSync.postAuthGate.value != null,
                    promptSkippedPostAuth = SupabaseSync.postAuthSkipped.value,
                    launchHolder = com.kennyb1201.kbstream.ui.sync.LaunchDialogGate
                        .holderDiagnosticName
                )
            )
            // One word per SECRET row this device has seen (field 2026-12-13):
            // "the keys never arrived" reads the same whether the cloud held no
            // row, the envelope would not open, the row was retired or deleted,
            // or the stamp gate refused it as stale. This is the difference.
            com.kennyb1201.kbstream.data.sync.secret.SyncSecretTrace.verdictLines()
                .takeIf { rows -> rows.isNotEmpty() }
                ?.let { rows ->
                    appendLine()
                    append("secret rows: " + rows.joinToString(" "))
                }
            SupabaseSync.parkedOutboxRows().takeIf { it.isNotEmpty() }?.let { parked ->
                appendLine()
                append(SyncPushDiagnostics.parkedLine(parked))
            }
            if (outbox.isNotEmpty()) {
                appendLine()
                append("pending rows: ")
                append(outbox.joinToString(", "))
            }
        }
    }

    /**
     * What the tracker sessions did with the account (spec 2026-11-13).
     *
     * Two facts a paste could not show before: the auth rows this device
     * published on its last push, and the outcome of each session pull this
     * process saw ([AuthSyncTrace]). Keys, profile labels and outcomes only -
     * never a token, a viewer name or an account id.
     */
    private fun authSyncLine(context: Context): String {
        val profiles = ProfileManager.profiles.value
        val published = SupabaseSync.lastPushedPrefKeys.value
            .split(',')
            .filter { it in AUTH_SYNC_KEYS }
        val pulled = AuthSyncTrace.events().takeLast(MAX_AUTH_SYNC_EVENTS).map { event ->
            val who = event.profileId?.let { profileLabel(profiles, it) } ?: "global"
            "${event.key.removeSuffix("_auth")}=$who/${event.outcome}"
        }
        // F6 (spec 2026-12-11): the last refresh verdict per tracker, so a
        // "it disconnected by itself" paste can tell a rotation race the device
        // ADOPTED from a grant that was actually refused.
        val refreshes = com.kennyb1201.kbstream.data.sync.TrackerRefreshTrace.line(context)
        return "sync auth: published=${published.joinToString(",").ifEmpty { "none" }} " +
            "pulled=${pulled.joinToString(",").ifEmpty { "none" }}" +
            if (refreshes.isEmpty()) "" else "\n" + refreshes
    }

    /**
     * The home order's own sync leg (spec 2026-11-27).
     *
     * Stamps from the durable prefs - the active profile's edit stamp and the
     * stamp the last queued push carried - so a paste after a force-stop still
     * answers; the pull decision comes from [HomeOrderSyncTrace], because a
     * rejected pull is a moment rather than a stored fact. Representative of the
     * ACTIVE profile's arrangement: a sibling profile's row is applied when that
     * profile is switched to.
     */
    private fun homeOrderLine(context: Context): String =
        homeOrderSyncLine(
            localStampMs =
                PrefsPayloadBuilder.homeOrderSyncedAt(
                    context,
                    ProfileStorage.activeProfileId(context)
                ),
            pushedUpdatedAtMs = SupabaseSync.lastPushedHomeOrderAt(context),
            lastPull = HomeOrderSyncTrace.lastPull()
        ) { ms -> absoluteOrNever(ms) }

    /**
     * Where the app's bytes actually are.
     *
     * "Why is KBStream using 1.6 GB?" was previously unanswerable from the
     * outside: every candidate store is invisible from the UI, and the answer
     * is a different one per install. Four lines settle it now, and between
     * them they account for the whole number the platform charges the app:
     *
     *  - `storage:` the totals. `code` is the installed APK (plus any extracted
     *    native libraries) — libmpv and the FFmpeg decoder make that a fixed
     *    ~120 MB that no setting can trim, which is worth knowing before
     *    hunting for a leak. `data` is everything under the app's data
     *    directory, `cache/` included; `cache` is the re-downloadable share of
     *    it, i.e. the only part that can be cleared without losing anything.
     *  - `storage stores:` the stores that are NOT cache — the
     *    `tmdb_json_cache` table next to its row count (a wide gap between it
     *    and the history database's size is free pages a delete released but
     *    never returned, which is what
     *    [com.kennyb1201.kbstream.data.cache.TmdbJsonCacheMaintenance]
     *    reclaims), plus the `files/`, `shared_prefs/` and `files/datastore/`
     *    totals. Preference stores move from the second to the third the first
     *    time a build opens them, so a device part way through that migration
     *    splits its prefs between the two - reporting only one would show the
     *    other as missing bytes.
     *  - `storage caches:` every cache child over [STORAGE_MIN_BYTES], largest
     *    first. Enumerated rather than checked against a fixed list of names:
     *    the list used to name four directories by hand, so a cache added later
     *    was invisible to the very report meant to find it.
     *  - `storage dbs:` every `*.db` the app owns, largest first — the history
     *    database, each PROFILE's scoped history database, and each profile's
     *    guide. The guide is per profile (`iptv_epg_<id>.db`), so naming the
     *    default file would have hidden every other profile's.
     *
     * Every database figure is the whole FOOTPRINT, sidecars included (see
     * [dbBytes]), because in WAL mode the main file is not where a big write
     * lands.
     */
    private suspend fun storageLine(context: Context): String = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val dataDir = java.io.File(context.applicationInfo.dataDir)
            val cache = WatchHistoryDatabase.getInstance(context).tmdbJsonCacheDao()
            val jsonBytes = cache.totalBytes() ?: 0L
            val jsonRows = cache.count()
            // The season prefix's share of the table (2026-12-07). The Fire TV
            // paste of that day had `seasonSrc mem:12228 disk:0 net:7208` beside
            // `jsonCache=26MB/4038row`: no season list ever came back off disk,
            // and the total could not say whether the rows were never written,
            // written and evicted at the 4,000-row ceiling, or present under keys
            // a later session does not ask for. Only the prefix can.
            val jsonSeasonRows = runCatchingCancellable {
                cache.countByPattern("season:%")
            }.getOrDefault(0)

            buildString {
                append("storage: code=").append(mb(codeBytes(context)))
                append(" data=").append(mb(dirBytes(dataDir)))
                append(" cache=").append(mb(dirBytes(context.cacheDir)))
                appendLine()
                append("storage stores: jsonCache=").append(mb(jsonBytes))
                    .append("/").append(jsonRows).append("row")
                    .append(" season=").append(jsonSeasonRows)
                append(" files=").append(mb(dirBytes(context.filesDir)))
                append(" prefs=").append(mb(dirBytes(java.io.File(dataDir, "shared_prefs"))))
                    .append(" datastore=").append(mb(dirBytes(java.io.File(context.filesDir, "datastore"))))
                appendLine()
                append("storage caches: ").append(cacheBreakdown(context))
                appendLine()
                // F6 (spec 2026-12-08): the cap every store above is held to.
                // Without it `jsonCache=64MB/9338row` cannot be read as "at its
                // ceiling" rather than "unbounded". Each number is printed
                // from the constant that enforces it.
                append(
                    com.kennyb1201.kbstream.data.cache.StorageCaps.line(
                        mediaCacheMaxBytes =
                            com.kennyb1201.kbstream.data.player.StreamDiskCache.MAX_BYTES,
                        jsonCacheMaxBytes =
                            com.kennyb1201.kbstream.data.cache.TmdbJsonCacheMaintenance.MAX_BYTES,
                        jsonCacheMaxRows =
                            com.kennyb1201.kbstream.data.cache.TmdbJsonCacheMaintenance.MAX_ROWS,
                        epgPastMs = com.kennyb1201.kbstream.data.iptv.EpgWindow.PAST_MS,
                        epgFutureMs = com.kennyb1201.kbstream.data.iptv.EpgWindow.FUTURE_MS
                    )
                )
                appendLine()
                append("storage dbs: ").append(databaseLine(context, dataDir))
            }
        }.getOrElse { "storage: unavailable (${it.message})" }
    }

    /**
     * The installed code: the APK plus its splits, and the native-library
     * directory when the platform extracted the `.so` files out of them.
     *
     * This is the floor under the app's size, not a leak: the release APK is
     * ~126 MB, almost all of it libmpv and the FFmpeg decoder. Reporting it is
     * what stops the rest of the accounting from looking short by a fixed
     * hundred megabytes. Returns 0 when the package manager will not say.
     */
    private fun codeBytes(context: Context): Long = runCatching {
        val info = context.packageManager.getApplicationInfo(context.packageName, 0)
        val apks = buildList {
            info.splitSourceDirs?.toList()?.let { addAll(it) }
            add(info.sourceDir)
        }.filterNotNull().distinct()
        apks.sumOf { java.io.File(it).length() } +
            (info.nativeLibraryDir?.let { dirBytes(java.io.File(it)) } ?: 0L)
    }.getOrDefault(0L)

    /**
     * Cache children worth naming, largest first, with the rest summed.
     *
     * Only cache — [context.cacheDir] is a directory the platform may clear
     * itself, so everything named here is re-downloadable and safe to drop.
     */
    private fun cacheBreakdown(context: Context): String {
        val sizes = context.cacheDir.listFiles().orEmpty()
            .map { file -> file.name to if (file.isDirectory) dirBytes(file) else file.length() }
            .filter { it.second >= STORAGE_MIN_BYTES }
            .sortedByDescending { it.second }
        if (sizes.isEmpty()) return "empty"
        val named = sizes.take(MAX_CACHE_ENTRIES)
            .joinToString(" ") { (name, bytes) -> "$name=${mb(bytes)}" }
        val rest = sizes.drop(MAX_CACHE_ENTRIES).sumOf { it.second }
        return if (rest > 0L) "$named other=${mb(rest)}" else named
    }

    /**
     * Every SQLite file the app owns, largest first.
     *
     * Read from the directory rather than from a list of known names: the app
     * keeps one scoped history database and one guide per profile, so the set
     * of files on disk is a function of how many profiles exist — something a
     * hardcoded pair of names could not follow — and a guide is named after its
     * profile's PLAYLIST when another profile is on it, so it is a function of
     * how many playlists exist too (see
     * [com.kennyb1201.kbstream.data.iptv.GuideFiles]).
     */
    private fun databaseLine(context: Context, dataDir: java.io.File): String {
        // A guide also carries its AGE, and that is what makes this line
        // actionable: a 456MB guide last written three weeks ago is a profile
        // nobody has used (GuideStorage drops it), while 173MB written two
        // hours ago is one in active use, where the only lever left is the
        // import window. Every other database here is written as the app runs,
        // so an age would mean nothing.
        //
        // A guide more than one profile is on says so (`(2h,3p)`): profiles
        // sharing a playlist share one guide file, so how many copies appear
        // here is a function of how many PLAYLISTS the device is on - and the
        // count is what tells the two apart.
        val owners = guideOwners(context)
        val dbs = java.io.File(dataDir, "databases").listFiles().orEmpty()
            .filter { it.isFile && it.name.endsWith(".db") }
            .map { Triple(it.name, dbBytes(it), it.lastModified()) }
            .filter { it.second >= STORAGE_MIN_BYTES }
            .sortedByDescending { it.second }
        if (dbs.isEmpty()) return "none over 1MB"
        val named = dbs.take(MAX_DB_ENTRIES)
            .joinToString(" ") { (name, bytes, modified) ->
                val profiles = owners[name].orEmpty().size
                val suffix = when {
                    !isGuideDb(name) -> ""
                    profiles > 1 -> "(${fileAge(modified)},${profiles}p)"
                    else -> "(${fileAge(modified)})"
                }
                "$name=${mb(bytes)}$suffix"
            }
        val more = dbs.size - MAX_DB_ENTRIES
        return if (more > 0) "$named +$more more" else named
    }

    /**
     * How many profiles each guide file belongs to, by file name — empty when the
     * naming cannot be read (a device with no profiles yet), which leaves the
     * report exactly as it was before.
     */
    private fun guideOwners(context: Context): Map<String, List<String>> =
        runCatching {
            com.kennyb1201.kbstream.data.iptv.GuideFiles
                .expectedNameByProfile(context)
                .entries
                .groupBy({ entry -> entry.value }, { entry -> entry.key })
        }.getOrDefault(emptyMap())

    private fun isGuideDb(name: String): Boolean =
        name == com.kennyb1201.kbstream.data.iptv.GuideStorage.LEGACY_DB_NAME ||
            name.endsWith(com.kennyb1201.kbstream.data.iptv.GuideStorage.DB_SUFFIX)

    /** Coarse age of a file: hours under two days, whole days beyond that. */
    private fun fileAge(modifiedMs: Long): String {
        if (modifiedMs <= 0L) return "unknown"
        val hours = (System.currentTimeMillis() - modifiedMs) / 3_600_000L
        return if (hours < 48L) "${hours}h" else "${hours / 24L}d"
    }

    private fun mb(bytes: Long): String = "${bytes / 1_048_576}MB"

    /**
     * Bytes occupied by the SQLite database [file] as a whole: the file plus
     * its `-wal`/`-shm` sidecars.
     *
     * The sidecars are not rounding error. Both databases run in WAL mode, and
     * a single large transaction (an EPG import is thousands of inserts) sits
     * in `<file>-wal` until SQLite checkpoints it back, which it does on its
     * own schedule and in pages. Measuring the main file alone would report a
     * guide that was just imported as a handful of megabytes and leave the
     * rest of the app's total unexplained — the exact question this line
     * exists to answer.
     */
    private fun dbBytes(file: java.io.File): Long =
        listOf(file, java.io.File("${file.path}-wal"), java.io.File("${file.path}-shm"))
            .sumOf { if (it.exists()) it.length() else 0L }

    /** Recursive size of [dir], or 0 when it does not exist. */
    private fun dirBytes(dir: java.io.File): Long {
        if (!dir.exists()) return 0L
        var total = 0L
        val pending = ArrayDeque<java.io.File>()
        pending.addLast(dir)
        while (pending.isNotEmpty()) {
            val next = pending.removeLast()
            val children = next.listFiles() ?: continue
            children.forEach { child ->
                if (child.isDirectory) pending.addLast(child) else total += child.length()
            }
        }
        return total
    }

    /**
     * Accent diagnostics line (Batch C3): stored index + custom ARGB, the
     * dynamic-colour switch, and the LIVE KBAccent / KBAccentText colours the
     * markers actually paint. One paste convicts a white marker or a stale
     * sync pair without guessing.
     */
    private fun accentLine(context: Context): String {
        val index = AppPreferences.getAccentIndex(context, 0)
        val custom = AppPreferences.getCustomAccent(context)
        val dynamic = AppPreferences.getDynamicColor(context)
        return "accent: index=$index custom=#%08X dynamic=$dynamic live=#%08X text=#%08X"
            .format(
                custom,
                com.kennyb1201.kbstream.ui.theme.KBAccent.toArgb(),
                com.kennyb1201.kbstream.ui.theme.KBAccentText.toArgb()
            )
    }

    private suspend fun localLine(context: Context): String = withContext(Dispatchers.IO) {
        val counts = runCatching {
            val db = WatchHistoryDatabase.getInstanceScoped(context)
            "${db.watchedStatusDao().count()} watched-cache / " +
                "${db.watchHistoryDao().count()} history"
        }.getOrElse { "unavailable (${it.message})" }
        "local: $counts"
    }

    /**
     * The guide's own state, per configured source.
     *
     * One line per source, because the failure this exists for is per source: a
     * provider that answers `304` to a device whose rows have aged out keeps the
     * guide empty while the file, its size and its timestamp all look healthy.
     * `channels=0` is "never imported", `channels>0` with
     * `programsInWindow=0` is "the schedule aged out (or was skipped)" - the
     * state that used to be invisible - `newestProgramEnd` in the past is "the
     * feed itself is frozen" (the second field report's state: TiviMate on the
     * same feed was empty too), and `validators=yes` is what would let a
     * conditional fetch be honored on the next refresh.
     *
     * Null when no guide source is configured: an absent line is a fact too.
     */
    private suspend fun guideLine(context: Context): String? {
        val rows = runCatching { IptvRepository.shared(context).guideStateRows() }
            .getOrNull()
            .orEmpty()
        if (rows.isEmpty()) return null
        return buildString {
            append("guide: ${rows.size} source(s)")
            rows.forEach { row ->
                appendLine()
                append("  ${Redaction.url(row.url)}: channels=${row.channels} ")
                append("programsInWindow=${row.programsInWindow} ")
                // The grid's row yield (spec 2026-11-14, F2): channels holding at
                // least one program in the window, against the channels the
                // source holds. Programs can exist on a handful of channels and
                // still draw an empty grid, and then the refresh is not the bug.
                append("rowsWithPrograms=${row.channelsWithPrograms}/${row.channels} ")
                append("newestProgramEnd=")
                append(
                    row.newestProgramEndMs
                        ?.let { DateFormats.time(it, DateFormats.DATE_TIME_SECONDS) }
                        ?: "none"
                )
                append(" validators=${if (row.hasValidators) "yes" else "no"}")
                row.lastImport?.let { run ->
                    append(" lastBytes=${run.bytesRead}")
                    append(" lastParsed=${run.parsedPrograms}")
                    append(" lastKept=${run.keptPrograms}")
                    append(" lastTruncatedFields=${run.truncatedFields}")
                    append(" lastOutcome=${run.outcome}")
                    run.dbBytes?.let { append(" dbBytes=$it") }
                    run.freeBytes?.let { append(" freeBytes=$it") }
                }
            }
        }
    }

    /**
     * The guide REFRESH's own outcome - the half of a blank guide the state line
     * cannot see.
     *
     * Field 2026-11-12 (Fire TV Stick, 0.9.253): `guide: 1 source(s)
     * channels=15425 programsInWindow=0 newestProgramEnd=none`, a 23 MB EPG
     * database against 194 MB on the TCL, and a guide that went blank
     * repeatedly until a manual reimport. Nothing in the paste could tell three
     * different mechanisms apart:
     *
     *  - the periodic refresh never RUNS on this box (Fire OS/Doze/constraints,
     *    or a request that was cancelled - `WORKER`),
     *  - the refresh runs and FAILS (download, parse or write - `failing`,
     *    `emptyRuns`, `stall`),
     *  - the stored window simply expired and nothing on the path noticed (the
     *    entry check's own answer - `endsAt`, `ageStale`, `entry`).
     *
     * Every field is state an existing writer already keeps: the freshness
     * marker the worker and the in-app import both write, the failing/empty-run
     * pair the worker records, the stall stamp the watchdog writes, the
     * per-source stamps, and WorkManager's own view of the job. Nothing here is
     * computed for the report's benefit; `entry` is the same
     * [GuideRefreshPolicy.urgency] the Guide screen decides with, so the paste
     * says what the NEXT open of the Guide will do, not what it ought to do.
     *
     * Counts and timestamps only - no URLs (the guide line's per-source rows are
     * already redacted) and never key material.
     */
    private suspend fun guideQueryPlanLine(context: Context): String? =
        runCatching { IptvRepository.shared(context).guideQueryPlanLine() }.getOrNull()

    private suspend fun guideRefreshLine(context: Context): String? = withContext(Dispatchers.IO) {
        val prefs = runCatching {
            Prefs.file(context, ProfileStorage.prefsName(context, EPG_PREFS_NAME))
        }.getOrNull() ?: return@withContext null
        val now = System.currentTimeMillis()
        val lastImport = prefs.getLong(KEY_EPG_UPDATED_AT, 0L)
        val attempt = prefs.getLong(KEY_EPG_ATTEMPT_AT, 0L)
        val stall = prefs.getLong(KEY_EPG_LAST_STALL_AT, 0L)
        // The entry check's two inputs beyond the marker: where the window
        // actually ends, and whether the marker was written about the file this
        // install would open now.
        val newestProgramEnd = runCatching {
            IptvRepository.shared(context).newestGuideProgramEndMs()
        }.getOrNull()
        val endsAt = GuideRefreshPolicy.windowEnd(newestProgramEnd, lastImport)
        // The same comparison the Guide screen's own check makes, through the same
        // function, so the reported input is the decision's input.
        val fileMoved = runCatching {
            val activeFile = IptvDatabase.activeFileName(context)
            !markerMatchesGuideFile(
                recordedName = prefs.getString(KEY_EPG_DB_NAME, null),
                activeName = activeFile,
                profileId = ProfileStorage.activeProfileId(context)
            )
        }.getOrDefault(false)
        val ageStale = lastImport == 0L ||
            now - lastImport >= GuideRefreshPolicy.AGE_STALE_MS ||
            fileMoved
        val urgency = GuideRefreshPolicy.urgency(endsAt, now, ageStale, attempt)
        val sources = runCatching { GuideFiles.guideUrls(context).size }.getOrDefault(0)
        val work = EpgRefreshScheduler.scheduledWork(context)
        val outcome = prefs.getString(EpgRefreshDiagnostics.KEY_LAST_OUTCOME, null)
        val outcomeAt = prefs.getLong(EpgRefreshDiagnostics.KEY_LAST_OUTCOME_AT, 0L)
        buildString {
            append("guide: refresh lastImport=")
            append(timeOrNone(lastImport))
            append(" age=").append(elapsed(now, lastImport))
            append(" failing=")
            append(if (prefs.getBoolean(KEY_EPG_REFRESH_FAILING, false)) "yes" else "no")
            append(" emptyRuns=").append(prefs.getInt(KEY_EPG_EMPTY_RUNS, 0))
            append(" attempt=").append(elapsed(now, attempt))
            append(" stall=").append(elapsed(now, stall))
            append(" sources=").append(sources)
            append(" stamped=").append(GuideSourceStamps.read(prefs).size)
            append(" endsAt=").append(timeOrNone(endsAt ?: 0L))
            append(" ageStale=").append(if (ageStale) "yes" else "no")
            append(" fileMoved=").append(if (fileMoved) "yes" else "no")
            append(" entry=").append(urgency.name)
            append(" worker=").append(work.state)
            append(" next=").append(until(now, work.nextRunAtMs ?: 0L))
            append(" attempts=").append(work.attempts)
            // What the last pass DECIDED and what each source did (spec
            // 2026-11-14, F1c). The flags above were all clean through a
            // 22-hour gap; this is the field that says why each pass imported
            // nothing - fresh, deferred for playback, timed out, threw, or was
            // stopped by WorkManager mid-import.
            append(" outcome=").append(outcome ?: "none")
            append(" outcomeAge=").append(elapsed(now, outcomeAt))
            append(" aborts=").append(prefs.getInt(EpgRefreshDiagnostics.KEY_ABORT_STREAK, 0))
        }
    }

    private fun timeOrNone(epochMs: Long): String =
        if (epochMs <= 0L) "none" else DateFormats.time(epochMs, DateFormats.DATE_TIME_SECONDS)

    /** A past stamp as an age: `none`, `12m`, `5h 20m`, `1d 3h`. */
    private fun elapsed(nowMs: Long, atMs: Long): String {
        if (atMs <= 0L) return "none"
        val delta = nowMs - atMs
        // A stamp in the future is a clock that was put back, not an age.
        if (delta <= 0L) return "now"
        val minutes = delta / 60_000
        val hours = minutes / 60
        val days = hours / 24
        return when {
            days > 0 -> "${days}d ${hours % 24}h"
            hours > 0 -> "${hours}h ${minutes % 60}m"
            else -> "${minutes}m"
        }
    }

    /**
     * A FUTURE stamp as a countdown: `none`, `in 12m`, `in 5h 20m`.
     *
     * `Long.MAX_VALUE` means WorkManager has no next run for the job (and is
     * what it reports while a run is in flight), not a run two and a half
     * trillion hours away - the field paste's `next=in 2562047289488h 51m` was
     * this formatter reading that sentinel literally (spec 2026-11-14, F3). The
     * rule lives in [EpgRefreshDiagnostics.countdown] so it is unit tested.
     */
    private fun until(nowMs: Long, atMs: Long): String =
        EpgRefreshDiagnostics.countdown(nowMs, atMs)

    /**
     * Which guide source resolved each playlist channel, and which channels
     * nothing resolved.
     *
     * Built from state that is already there - this profile's cached playlist
     * and the guide snapshots the lineup query reads - so it performs no import,
     * no playlist fetch and no program query, and costs a map walk rather than a
     * query per channel. A profile with no cached lineup says so in one line
     * instead of contributing nothing: an absent section would read as "every
     * channel matched".
     *
     * Source URLs go through [Redaction.url], the same redaction the guide line
     * above uses; the channel rows carry name, tvg-id and group only, never a
     * stream URL (an Xtream provider keeps the account in that path).
     */
    private suspend fun guideMatchLines(context: Context): List<String> = withContext(Dispatchers.IO) {
        val report = runCatchingCancellable {
            IptvRepository.shared(context).guideMatchReport()
        }.getOrNull()
        guideMatchSectionLines(report, Redaction::url)
    }

    /**
     * Badge evidence, per profile.
     *
     * Watched markers and eye badges are the one surface that depends on four
     * independent things at once: the profile's OWN stores, that profile's
     * Simkl session, the MDBList snapshot, and a display pref. "The badges are
     * wrong on the other TV" is therefore unresolvable from the outside
     * without seeing all four side by side — so every field here is read
     * straight from the profile's own store, whether or not it is active.
     *
     * cache = watched/eye/total rows; `*` marks the active profile.
     */
    private suspend fun markerLines(context: Context): List<String> = withContext(Dispatchers.IO) {
        val eyeBadge = runCatching {
            AppPreferences.getPosterPartialWatchBadge(context)
        }.getOrNull()
        val profiles = ProfileManager.profiles.value
        val activeId = ProfileManager.activeProfile.value?.id
        val lines = mutableListOf(
            "markers: eyeBadge=${eyeBadge ?: "?"} (active=${profileLabel(profiles, activeId)})"
        )
        // The switch that decides whether a d-pad HOLD glides the row or steps
        // card by card (see rememberHoldToGlide). The walk split files every
        // frame by it, so `walkSplit glide(none ons=0)` has two readings - this
        // switch off, or a walk that never held - and until the 0.9.654 paste
        // there was no line in the report that could tell them apart. Read on
        // this pass because the markers above already read the profile's own
        // display switches here.
        runCatching { AppPreferences.getHoldToGlide(context) }.getOrNull()?.let { on ->
            lines += "home: holdToGlide=$on"
        }
        // What the hook itself did, beside the switch it was COMPOSED with (see
        // GlideProbe): a five-second hold that glided nothing and a switch that
        // reads on are consistent with four other failures, and this line names
        // which one. `ev=0` is a hook that never saw the key at all, `own=0` with
        // `ev>0` is a key that is not this lane's (Up is not a glide key), `arm=0`
        // with `d=1` is a remote that releases between repeats, `nf>0` is a list
        // that did not hold the focus, and `st>0` is a glide that ran while the
        // walk split filed its frames as steps. One line per SURFACE that saw a
        // key: `glideHook[search]` is Search's own lanes, never Home's.
        com.kennyb1201.kbstream.ui.home.GlideProbe.lines()?.let { lines += it }
        // What the walk-quiet gate did (see WalkQuietGate, 2026-12-06): the
        // bulk passes that stood aside while the viewer moved, and for how long.
        // `yields=0` beside a walk line is the finding - either nothing armed the
        // window or no bulk pass reached an item boundary to ask.
        lines += com.kennyb1201.kbstream.ui.components.walkQuiet.line()
        // Round 2 D2: gate coverage per producer, settle-release stagger, and
        // the shared decoder arbiter's queue/reserved slot/preemptions.
        lines += com.kennyb1201.kbstream.ui.components.walkQuiet.coverageLine()
        lines += com.kennyb1201.kbstream.ui.components.settleRelease.line()
        lines += com.kennyb1201.kbstream.ui.components.decoderArbiter.line()
        profiles.forEach { profile ->
            val marker = if (profile.id == activeId) "*" else " "
            // The three later tracker sessions sit beside Simkl's for the reason
            // this line exists: "connected here, false there" is what tells
            // "never connected on this device" apart from "connected but not
            // syncing" (spec 2026-11-13, F6.1). Connected yes/no only.
            val stats = watchedCacheStats(context, profile.id)
            val legSnapshot =
                com.kennyb1201.kbstream.data.watched.MarkerLegRegistry.snapshot(profile.id)
            lines += "  marker$marker${profileLabel(profiles, profile.id)}: " +
                "simkl=${simklConnected(context, profile.id)}" +
                " kitsu=${kitsuConnected(context, profile.id)}" +
                " mal=${malConnected(context, profile.id)}" +
                " anilist=${anilistConnected(context, profile.id)}" +
                " overrides=${overridesCount(context, profile.id)}" +
                " removedStamps=${removedStampsCount(context, profile.id)}" +
                " cache=${stats?.cache ?: "unreadable"}" +
                " stalePos=${stats?.stalePos ?: 0}" +
                " held=${legSnapshot?.held ?: 0}"
            legSnapshot?.legs?.forEach { leg ->
                val answer =
                    when {
                        !leg.configured -> "unconfigured"
                        leg.answered && leg.stale -> "stale"
                        leg.answered -> "fresh"
                        else -> "no"
                    }
                val sets =
                    if (leg.leg == com.kennyb1201.kbstream.data.watched.MarkerLeg.SIMKL_MOVIES) {
                        "m:${leg.movieKeys}"
                    } else {
                        "s:${leg.showKeys}${if (leg.episodeKeys > 0) "/${leg.episodeKeys}" else ""}"
                    }
                lines += "    leg ${leg.leg.id}${leg.leg.name.removePrefix("SIMKL_").lowercase().takeIf { leg.leg.name.startsWith("SIMKL_") }?.let { "[$it]" }.orEmpty()}: " +
                    "configured=${leg.configured} answered=$answer" +
                    (leg.reason?.let { " reason=$it" } ?: "") +
                    (if (leg.answered && leg.answerAtMs > 0L) {
                        " age=${com.kennyb1201.kbstream.data.watched.MarkerLegGate.formatAge(System.currentTimeMillis() - leg.answerAtMs)}"
                    } else {
                        ""
                    }) +
                    " sets=$sets"
            }
        }
        lines
    }

    private data class WatchedCacheStats(
        val cache: String,
        val stalePos: Int
    )

    /** Fresh/stale counts from a profile's own watched-status cache. */
    private fun watchedCacheStats(context: Context, profileId: String): WatchedCacheStats? = runCatching {
        val file = context.getDatabasePath(
            ProfileStorage.dbName(profileId, "kbstream_watch_history")
        )
        if (!file.exists()) return@runCatching WatchedCacheStats("none", 0)
        val staleBefore = System.currentTimeMillis() - 6L * 60L * 60L * 1000L
        // Read-write, not read-only: a read-only open of a WAL database can
        // fail outright when the -wal/-shm pair needs recovery. The
        // existence check above is what keeps this from CREATING a database.
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.rawQuery(
                "SELECT COUNT(*), " +
                    "SUM(CASE WHEN isWatched THEN 1 ELSE 0 END), " +
                    "SUM(CASE WHEN isPartiallyWatched THEN 1 ELSE 0 END), " +
                    "SUM(CASE WHEN (isWatched = 1 OR isPartiallyWatched = 1) " +
                    "AND updatedAt < ? THEN 1 ELSE 0 END) " +
                    "FROM watched_status_cache",
                arrayOf(staleBefore.toString())
            ).use { cursor ->
                if (!cursor.moveToFirst()) return@use WatchedCacheStats("empty", 0)
                WatchedCacheStats(
                    cache = "${cursor.getInt(1)}/${cursor.getInt(2)}/${cursor.getInt(0)}",
                    stalePos = cursor.getInt(3)
                )
            }
        }
    }.getOrNull()

    private fun removedStampsCount(context: Context, profileId: String): Int = runCatching {
        Prefs.file(context, ProfileStorage.prefsName(profileId, "kbstream_watched_overrides"))
            .getString(
                com.kennyb1201.kbstream.data.sync.WatchedOverridesRules.REMOVED_KEY,
                null
            )
            ?.let { com.kennyb1201.kbstream.data.sync.WatchedOverridesRules.decodeStamps(it).size }
            ?: 0
    }.getOrDefault(0)

    /** Manual "Mark as Watched" keys — they override everything from Simkl. */
    private fun overridesCount(context: Context, profileId: String): Int = runCatching {
        Prefs.file(context, ProfileStorage.prefsName(profileId, "kbstream_watched_overrides")).getStringSet("watched_overrides", emptySet())?.size ?: 0
    }.getOrDefault(0)

    /**
     * Simkl is PER PROFILE (the session lives in the profile's scoped store),
     * so "Simkl is connected" on one profile says nothing about the next one.
     */
    private fun simklConnected(context: Context, profileId: String): Boolean = runCatching {
        // Through SecureTokenStore, matching Simkl's own store name so the
        // "Simkl is connected" line reports what Simkl thinks, now that store
        // is encrypted.
        com.kennyb1201.kbstream.data.security.SecureTokenStore.prefs(
            context,
            ProfileStorage.prefsName(profileId, "simkl_auth"),
            legacyPlaintext = true
        ).getString("access_token", null)?.isNotBlank() == true
    }.getOrDefault(false)

    /** Kitsu's half of the per-profile session line, read from its own store. */
    private fun kitsuConnected(context: Context, profileId: String): Boolean = runCatching {
        com.kennyb1201.kbstream.data.kitsu.KitsuTokenStore(context, profileId).hasSession()
    }.getOrDefault(false)

    /** MAL's half, same rule as [simklConnected]. */
    private fun malConnected(context: Context, profileId: String): Boolean = runCatching {
        com.kennyb1201.kbstream.data.mal.MalTokenStore(context, profileId).hasSession()
    }.getOrDefault(false)

    /**
     * AniList's half. A session whose JWT has expired still counts as present:
     * this line reports what the STORE holds, and the row's own state
     * (needs-reconnect) is a different question.
     */
    private fun anilistConnected(context: Context, profileId: String): Boolean = runCatching {
        com.kennyb1201.kbstream.data.anime.AniListTokenStore(context, profileId).hasSession()
    }.getOrDefault(false)

    private fun addonLine(context: Context): String {
        val manager = runCatching { AddonManager(context) }.getOrNull()
        val addons = runCatching { manager?.getInstalledAddons().orEmpty() }.getOrDefault(emptyList())
        val enabled = addons.count { it.enabled }
        val disabled = addons.size - enabled
        val lastMs = runCatching { manager?.lastAutoRefreshAt() ?: 0L }.getOrDefault(0L)
        val age = if (lastMs > 0L) {
            "${((System.currentTimeMillis() - lastMs) / 60_000L).coerceAtLeast(0L)}m"
        } else {
            "never"
        }
        // Batch H5: counts by state, refresh age, failure classes — names and
        // counts only, never manifest URLs.
        return "addons: ${addons.size} installed enabled=$enabled disabled=$disabled " +
            "lastRefreshAge=$age " +
            com.kennyb1201.kbstream.data.addon.AddonRefreshDiagnostics.line()
    }

    private fun appendRecentErrors(report: DiagnosticsSections) {
        val errors = CrashReporter.recentErrors()
        if (errors.isEmpty()) {
            report.appendLine("recent errors: none this session")
            return
        }
        report.appendLine("recent errors (${errors.size}):")
        for (error in errors) {
            report.appendLine("  ${DateFormats.time(error.atMs, DateFormats.TIME_SECONDS)} [${error.source}] ${error.summary}")
        }
    }

    private fun absoluteOrNever(ms: Long): String =
        if (ms <= 0L) "never" else DateFormats.time(ms, DateFormats.DATE_TIME_SECONDS)

    // The profile-scoped "iptv_prefs" keys `EpgRefreshWorker` and
    // `IptvViewModel` write. Spelled out here because diagnostics run outside
    // both, exactly as the worker spells out the ViewModel's.
    private const val EPG_PREFS_NAME = "iptv_prefs"
    private const val KEY_EPG_UPDATED_AT = "epg_updated_at"
    private const val KEY_EPG_ATTEMPT_AT = "epg_attempt_at"
    private const val KEY_EPG_LAST_STALL_AT = "epg_last_stall_at"
    private const val KEY_EPG_DB_NAME = "epg_db_name"
    private const val KEY_EPG_REFRESH_FAILING = "epg_refresh_failing"
    private const val KEY_EPG_EMPTY_RUNS = "epg_empty_runs"
}
