package com.kennyb1201.kbstream.ui.player

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.player.AudioLanguageGuard
import com.kennyb1201.kbstream.data.player.HearingPreferenceRules
import com.kennyb1201.kbstream.data.player.LanguageMatch
import com.kennyb1201.kbstream.data.player.PlayerTitlePrefs
import com.kennyb1201.kbstream.data.player.SystemCaptionRules
import com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace
import com.kennyb1201.kbstream.data.settings.AppPreferences

/**
 * Bridge between the Compose playback panel and [NativePlayerActivity].
 *
 * The panel lives in its own file and cannot reach the player, and the
 * activity's player plumbing sits far from its onCreate, so the panel reads and
 * writes Compose state here and the activity registers small appliers when a
 * session starts. Every user choice is (a) applied to the player immediately,
 * (b) remembered per title, and (c) reflected back into the panel's state.
 *
 * Per-title memory means "this show", so episode 2 opens with episode 1's audio
 * language, subtitle language and A/V offsets. "Auto" means "follow the global
 * Language settings", which is exactly the pre-memory behavior.
 */
internal object PlayerTrackBridge {

    private const val TAG = "PLAYER_TRACK_BRIDGE"

    /**
     * Same options the Language settings pane offers (Auto = follow the global
     * preference). Kept in one place here so the panel and the settings list
     * cannot drift apart.
     */
    val LANGUAGE_OPTIONS: List<Pair<String, String>> = listOf("Auto" to "") +
        com.kennyb1201.kbstream.data.settings.LanguageCodes.ALL.map {
            it.englishName to it.appCode
        }

    /**
     * Canonical stored spelling used by pills and memory: preserves the
     * Chinese script (zh-Hans/zh-Hant) instead of collapsing it through the
     * track-matching prefix rule.
     */
    fun canonicalLanguageCode(language: String?): String {
        val clean = language?.trim().orEmpty()
        if (clean.isEmpty()) return ""
        val direct = com.kennyb1201.kbstream.data.settings.LanguageCodes.canonicalCode(clean)
        if (direct != null) return direct
        val matched = LanguageMatch.canonical(clean) ?: return clean
        return com.kennyb1201.kbstream.data.settings.LanguageCodes.ALL
            .firstOrNull { it.appCode == matched }?.appCode ?: matched
    }

    /** True when the pill for [code] is the stored language (script-aware). */
    fun languagePillSelected(stored: String, code: String): Boolean {
        if (code.isBlank()) return stored.isBlank()
        val have = canonicalLanguageCode(stored)
        val want = canonicalLanguageCode(code)
        if (have.startsWith("zh") || want.startsWith("zh")) return have == want
        return have == want
    }

    /**
     * The in-player Auto choice inherits the global language. Name that
     * inheritance in the pill so Auto is not mistaken for ignoring the global
     * English (or other language) preference.
     */
    /** UI-facing language list: the Auto entry is localized, codes stay stable. */
    fun localizedLanguageOptions(
        context: Context,
        globalLanguage: String = ""
    ): List<Pair<String, String>> =
        playerLanguageOptions(globalLanguage).map { (label, code) ->
            val shown = if (code.isBlank() && label.startsWith("Auto")) {
                context.getString(R.string.player_language_auto) + label.removePrefix("Auto")
            } else {
                label
            }
            shown to code
        }

    fun playerLanguageOptions(globalLanguage: String): List<Pair<String, String>> {
        if (globalLanguage.isBlank()) return LANGUAGE_OPTIONS
        val globalName = languageName(globalLanguage)
        return LANGUAGE_OPTIONS.mapIndexed { index, (label, code) ->
            if (index == 0) "Auto · $globalName" to code else label to code
        }
    }

    fun languageName(language: String): String {
        val clean = language.trim()
        if (clean.isBlank()) return "Auto"
        val canonical = canonicalLanguageCode(clean)
        return LANGUAGE_OPTIONS.firstOrNull { (_, code) ->
            code.isNotBlank() && code == canonical
        }?.first ?: canonical.uppercase()
    }

    fun inheritedLanguageSummary(): String =
        languageSummary(
            audioLanguage = audioLanguage,
            subtitleLanguage = subtitleLanguage,
            globalAudioLanguage = globalAudioLanguage,
            globalSubtitleLanguage = globalSubtitleLanguage
        )

    /** Localized form of [inheritedLanguageSummary] for the player panel. */
    fun inheritedLanguageSummary(context: Context): String =
        languageSummary(
            context = context,
            audioLanguage = audioLanguage,
            subtitleLanguage = subtitleLanguage,
            globalAudioLanguage = globalAudioLanguage,
            globalSubtitleLanguage = globalSubtitleLanguage
        )

    /** Localized panel wording; the pure [languageSummary] stays for callers/tests. */
    fun languageSummary(
        context: Context,
        audioLanguage: String,
        subtitleLanguage: String,
        globalAudioLanguage: String,
        globalSubtitleLanguage: String
    ): String {
        val inherited = buildList {
            if (audioLanguage.isBlank()) {
                add(
                    context.getString(
                        R.string.player_language_memory_audio,
                        languageName(globalAudioLanguage)
                    )
                )
            }
            if (subtitleLanguage.isBlank()) {
                add(
                    context.getString(
                        R.string.player_language_memory_subtitles,
                        languageName(globalSubtitleLanguage)
                    )
                )
            }
        }
        return when {
            inherited.isEmpty() -> context.getString(R.string.player_language_memory_remembered)
            globalAudioLanguage.isBlank() && globalSubtitleLanguage.isBlank() ->
                context.getString(R.string.player_language_memory_auto_default)
            else -> context.getString(
                R.string.player_language_memory_follows,
                inherited.joinToString(" · ")
            )
        }
    }

    /**
     * The same wording, for a caller that holds these values itself: the MPV
     * player mirrors this panel and has to say the same thing about the same
     * stored preferences.
     */
    fun languageSummary(
        audioLanguage: String,
        subtitleLanguage: String,
        globalAudioLanguage: String,
        globalSubtitleLanguage: String
    ): String {
        val inherited = buildList {
            if (audioLanguage.isBlank()) {
                add("Audio ${languageName(globalAudioLanguage)}")
            }
            if (subtitleLanguage.isBlank()) {
                add("Subtitles ${languageName(globalSubtitleLanguage)}")
            }
        }
        return when {
            inherited.isEmpty() -> "Using this title's remembered languages"
            globalAudioLanguage.isBlank() && globalSubtitleLanguage.isBlank() ->
                "Auto uses each file's default tracks"
            else -> "Auto follows global: ${inherited.joinToString(" · ")}"
        }
    }

    /** Whether the active profile is a kids profile (language lock only). */
    fun isKidsProfile(): Boolean =
        runCatching {
            com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value
                ?.kidsMaxAge != null
        }.getOrDefault(false)

    /** Identity of the title playing now; null for live channels (no memory). */
    @Volatile
    var titleKey: String? = null
        private set

    /**
     * True when this session is a live channel (M1, release-readiness audit
     * 2026-11-10).
     *
     * A channel has no title key, so nothing here is remembered for it - but
     * "null title" is not the same fact, and this object had no live concept at
     * all. That gap UNDID the activity's live subtitle fix one listener later:
     * the activity disables the text track on live and latches the decision,
     * then this object's READY listener (registered after the activity's, so it
     * runs after its pass) re-armed a track from the global subtitle language on
     * every ready transition - first load, rebuffer and zap alike. Set from the
     * activity, where `isLiveChannel` is known. See [reapplyLanguageSelection].
     */
    @Volatile
    private var live = false

    /**
     * True when this session is a TRAILER (2026-12-07).
     *
     * The same shape as [live], and for the same reason: this object's READY
     * listener is registered after the activity's own pass, so whatever it does
     * here WINS. A trailer may play no subtitle by any route - not the global
     * mode, not the subtitle language, not a remembered pick, not a
     * fall-through - so the text half of every pass is a hard disable and the
     * two remembered-track passes are skipped outright. Unlike live, a manual
     * pick is not preserved: there is no manual pick to preserve, because the
     * player hides the control.
     *
     * Read by the playback panel too, so the subtitle rows leave with the button
     * ([PlayerPanelSection]).
     */
    @Volatile
    private var trailer = false

    /** Whether this session is a trailer, for the panel's own gating. */
    val isTrailerSession: Boolean get() = trailer

    /** One audio track of the playing file, as the panel lists it. */
    data class AudioTrackOption(
        val signature: String,
        val label: String,
        val selected: Boolean,
        /** Canonical language tag of the track, or blank when untagged. */
        val language: String = ""
    )

    // ── Panel state ────────────────────────────────────────────────────────
    var audioLanguage by mutableStateOf("")
        private set
    var subtitleLanguage by mutableStateOf("")
        private set
    var audioDelayMs by mutableStateOf(0)
        private set
    var subtitleOffsetMs by mutableStateOf(0)
        private set

    /** Audio tracks of the file that is playing right now (panel list). */
    var audioTracks by mutableStateOf<List<AudioTrackOption>>(emptyList())
        private set

    /** The specific audio track this show was set to, if any. */
    @Volatile
    var audioTrackSignature: String = ""
        private set

    /** The specific subtitle track this show was set to, if any. */
    @Volatile
    var subtitleTrackSignature: String = ""
        private set

    /**
     * The viewer turned subtitles OFF for this show (the picker's OFF row). Not
     * the same as "Auto": Auto follows the global subtitle mode, while this is
     * an explicit per-show refusal. The ready-time language pass clears it with
     * a hard disable, so a configured subtitle language cannot turn subtitles
     * back on against it - the "subtitles come back after a rebuffer" report.
     */
    @Volatile
    var subtitlesOff: Boolean = false

    /** Batch H4: whether the last picker track switch actually applied. */
    var lastTrackSwitchApplied: Boolean = true
        private set

    /**
     * The global subtitle mode (see [SubtitleModeRules]), published with the
     * global languages. The language pass must not arm a subtitle track when it
     * is not [SubtitleModeRules.ON], or a session the viewer set to Off gets
     * text on the first ready transition.
     */
    @Volatile
    private var subtitleMode: Int = SubtitleModeRules.DEFAULT

    /** Batch G3: hearing-impaired preference for the bridge's ranking pass. */
    @Volatile
    private var hearingPreference: String = HearingPreferenceRules.DEFAULT

    /**
     * Per-show audio tuning, or -1 for "follow the global setting". The global
     * values live in [PlayerAudioTuning] already; these are only the overrides
     * this title carries, and every change republishes the resolved values so
     * the audio processor picks them up on the next buffer.
     */
    var audioDownmix by mutableStateOf(-1)
        private set
    var audioDialogueBoost by mutableStateOf(-1)
        private set
    var audioVolumeBoostDb by mutableStateOf(-1)
        private set

    // ── Appliers registered by the activity ───────────────────────────────
    private var applyAudioLanguage: ((String) -> Unit)? = null
    private var applySubtitleLanguage: ((String) -> Unit)? = null
    private var applyAudioDelay: ((Int) -> Unit)? = null
    private var applySubtitleOffset: ((Int) -> Unit)? = null

    /**
     * The running player, so the panel can list its tracks and apply an
     * override. Registered with a weak reference by the activity.
     */
    private var playerProvider: (() -> Player?)? = null

    /**
     * Called the moment the viewer arms a subtitle track from the picker.
     *
     * The activity keeps an "armed by the auto-pick" marker that F1's
     * same-session bitmap re-pick reads before it may move a proven bitmap
     * track ([PlayerTrackBridge.chooseSubtitleTrack] is the one path a manual
     * track pick takes). A hand-picked caption must win over that rule for the
     * rest of the session (audit E-F1 latch discipline), so the marker is
     * dropped here rather than guessed from the selected track afterwards.
     */
    var onManualSubtitlePick: (() -> Unit)? = null

    /** One application per player instance; see [onPlayerAttached]. */
    @Volatile
    private var rememberedTrackApplied = false

    /**
     * The last audio signature whose miss was reported, so one FILE reports
     * once.
     *
     * A miss is retried on every READY transition (the flag above stays false,
     * which is deliberate - the tracks may arrive late), and each retry would
     * append the same line to a twelve-line ring. Cleared with the flag on a new
     * player, AND on a new file inside the same player (spec 2026-11-16, F4):
     * a source switch that reuses the player is a second file whose miss is
     * its own evidence, not a retry of the first one's.
     */
    private var reportedAudioMissFor: String? = null

    /** One re-assertion per player instance; see [applyRememberedSubtitleTrack]. */
    @Volatile
    private var rememberedSubtitleTrackApplied = false

    /**
     * One fall-through to the auto-pick per FILE, taken when a remembered
     * subtitle pick missed that file (see [applySubtitleFallThrough]).
     *
     * Per file rather than per player (spec 2026-11-16, F2): the resource that
     * switches source inside one player - a stream that dies, a next episode from
     * the same pool - reuses it, so a latch consumed on the first file used to
     * leave the second one on MPV's/Exo's default track instead of falling
     * through. Rearmed by [rearmFallThroughsForThisFile] when the file's track
     * list changes.
     */
    @Volatile
    private var subtitleFallThroughApplied = false

    /**
     * One fall-through to the language pass per FILE, taken when a remembered
     * AUDIO pick missed that file (see [applyAudioFallThrough]).
     * The subtitle latch's twin, and separate from it: one memory missing must
     * not consume the other's one attempt.
     */
    @Volatile
    private var audioFallThroughApplied = false

    /**
     * The audio track list the two latches above were last armed against, and
     * the text one beside it - the fingerprint that tells a NEW FILE from a
     * rebuffer (spec 2026-11-16, F1/F2).
     *
     * A rebuffer's READY re-reads the SAME list, so nothing is rearmed and the
     * fall-through stays spent; a source switch, a next episode, or tracks that
     * arrive after an early READY present a different list, so both latches (and
     * the miss line) are given back to that file. Null until the first pass.
     */
    private var armedAudioTracksFor: String? = null
    private var armedTextTracksFor: String? = null

    /** The player we already wired; [setPlayer] can repeat an instance. */
    @Volatile
    private var wiredPlayer: Player? = null

    fun register(
        applyAudioLanguage: (String) -> Unit,
        applySubtitleLanguage: (String) -> Unit,
        applyAudioDelay: (Int) -> Unit,
        applySubtitleOffset: (Int) -> Unit,
        playerProvider: () -> Player?,
        onManualSubtitlePick: (() -> Unit)? = null
    ) {
        this.applyAudioLanguage = applyAudioLanguage
        this.applySubtitleLanguage = applySubtitleLanguage
        this.applyAudioDelay = applyAudioDelay
        this.applySubtitleOffset = applySubtitleOffset
        this.playerProvider = playerProvider
        this.onManualSubtitlePick = onManualSubtitlePick
    }

    /**
     * Seeds the panel state for a new session: this title's remembered choices
     * when there are any, otherwise the global defaults. [titleKey] null (live
     * channel) disables remembering entirely.
     */
    fun loadFor(
        context: Context,
        titleKey: String?,
        globalAudioLanguage: String,
        globalSubtitleLanguage: String,
        // The activity's `isLiveChannel`. Not derivable from a null titleKey:
        // that also means "a title with no id yet", and the two need opposite
        // subtitle behavior (see [live]).
        isLive: Boolean = false,
        // The activity's `isTrailerSession`, likewise not derivable from the
        // name: the player names a trailer after its title now, so the word
        // "Trailer" is no longer a marker (see [trailer]).
        isTrailer: Boolean = false
    ) {
        this.titleKey = titleKey
        live = isLive
        trailer = isTrailer
        val remembered = PlayerTitlePrefs.get(context, titleKey)

        // "" is "Auto" = follow the global Language settings, which is exactly
        // how the player behaved before per-title memory existed.
        //
        // Canonicalized on the way in: a language remembered from picking a
        // specific track ("eng") must come back as the code the panel's pills
        // and the global setting use ("en"), or nothing lines up.
        audioLanguage = canonicalLanguageCode(remembered?.audioLang)
        subtitleLanguage = canonicalLanguageCode(remembered?.subtitleLang)
        audioDelayMs = remembered?.audioDelayMs ?: 0
        subtitleOffsetMs = (remembered?.subtitleOffsetMs ?: 0).coerceIn(-10_000, 10_000)
        audioTrackSignature = remembered?.audioTrackSignature.orEmpty()
        subtitleTrackSignature = remembered?.subtitleTrackSignature.orEmpty()
        subtitlesOff = remembered?.subtitleOff == true
        if (trailer) {
            // No remembered subtitle survives into a trailer: the title's own
            // language, the specific track and any per-show OFF are all about
            // the movie, not about its two-minute trailer. [reapplyLanguageSelection]
            // treats the session as off for text regardless; blanking these
            // keeps the panel from showing a choice that cannot apply.
            subtitleLanguage = ""
            subtitleTrackSignature = ""
            subtitlesOff = true
        }
        // -1 means "no override": the session then uses the global setting.
        audioDownmix = remembered?.audioDownmix ?: -1
        audioDialogueBoost = remembered?.audioDialogueBoost ?: -1
        audioVolumeBoostDb = remembered?.audioVolumeBoostDb ?: -1
        audioTracks = emptyList()
        rememberedTrackApplied = false
        rememberedSubtitleTrackApplied = false
        subtitleFallThroughApplied = false
        audioFallThroughApplied = false

        // Resolve global + override into the live tuning the processor reads.
        publishAudioTuning(context)
    }

    /** The global preference a title inherits when its own choice is "Auto". */
    private var globalAudioLanguage = ""
    private var globalSubtitleLanguage = ""

    fun setGlobalLanguages(audio: String, subtitle: String) {
        globalAudioLanguage = audio
        globalSubtitleLanguage = subtitle
    }

    /**
     * Publishes the global subtitle mode alongside the global languages. Read
     * by [reapplyLanguageSelection], which runs on every ready transition, so a
     * session the viewer set to Off cannot silently acquire subtitles when a
     * subtitle language happens to be configured.
     */
    fun setSubtitleMode(mode: Int) {
        subtitleMode = SubtitleModeRules.normalized(mode)
    }

    /** Publishes the profile's hearing-impaired subtitle preference (G3). */
    fun setHearingPreference(preference: String) {
        hearingPreference = HearingPreferenceRules.normalize(preference)
    }

    /** The bridge ranking's preference, for pure fallback tests. */
    internal fun currentHearingPreference(): String = hearingPreference

    /**
     * Publishes the audio tuning in effect for this session: the global defaults
     * from Settings, overridden by whatever this title remembers.
     *
     * Called when a session starts and after every panel change; the processor
     * reads [PlayerAudioTuning] per buffer, so this is all it takes to hear a
     * change.
     */
    fun publishAudioTuning(context: Context) {
        PlayerAudioTuning.apply(
            downmixTarget = audioDownmix.takeIf { it >= 0 }
                ?: AppPreferences.getAudioDownmix(context),
            dialogueBoost = audioDialogueBoost.takeIf { it >= 0 }
                ?: AppPreferences.getAudioDialogueBoost(context),
            volumeBoostDb = audioVolumeBoostDb.takeIf { it >= 0 }
                ?: AppPreferences.getAudioVolumeBoostDb(context),
            // Night Mode has no per-title override in v1: it is one global
            // toggle, read here so a session that started before the pref
            // changed republishes the same value every panel change.
            nightMode = AppPreferences.getAudioNightMode(context),
            nightStrength = NightStrength.fromStored(AppPreferences.getAudioNightStrength(context))
        )
    }

    // ── Audio tuning choices from the panel (per show) ─────────────────────

    /** [target] -1 = follow the global downmix setting. */
    fun chooseAudioDownmix(context: Context, target: Int) {
        audioDownmix = target
        persist(context)
        publishAudioTuning(context)
    }

    /**
     * [level] -1 = follow the global dialogue-boost setting, 0 = Off, and
     * [PlayerAudioTuning.DIALOGUE_MAX] is the top step the panels offer.
     */
    fun chooseAudioDialogueBoost(context: Context, level: Int) {
        audioDialogueBoost = level.coerceIn(-1, PlayerAudioTuning.DIALOGUE_MAX)
        persist(context)
        publishAudioTuning(context)
    }

    /** [db] -1 = follow the global volume-boost setting. */
    fun chooseAudioVolumeBoost(context: Context, db: Int) {
        audioVolumeBoostDb = db
        persist(context)
        publishAudioTuning(context)
    }

    /**
     * The language in force: the remembered track's own language first, then
     * this show's language, then the global preference. A stored pick whose
     * signature misses a re-encode still says which language the viewer chose.
     */
    private fun effectiveAudioLanguage(): String = LanguageMatch.playbackLanguage(
        audioTrackSignature,
        audioLanguage,
        globalAudioLanguage
    )

    private fun effectiveSubtitleLanguage(): String =
        subtitleLanguage.ifBlank { globalSubtitleLanguage }

    // ── User choices from the panel ───────────────────────────────────────

    /** [code] "" means Auto: the activity then falls back to the global pref. */
    fun chooseAudioLanguage(context: Context, code: String) {
        audioLanguage = code
        // A language choice means "any track in this language": drop the more
        // specific track choice so the two do not disagree.
        audioTrackSignature = ""
        persist(context)
        applyAudioLanguage?.invoke(code.ifBlank { globalAudioLanguage })
    }

    /**
     * Picks one specific audio track (e.g. the DD+ 5.1 rather than the stereo
     * mix of the same language), applies it now, and remembers it for the show.
     * [signature] "" means "Default": back to the language preference.
     */
    fun chooseAudioTrack(context: Context, signature: String) {
        val player = playerProvider?.invoke()
        audioTrackSignature = signature
        rememberedTrackApplied = true

        if (player == null) {
            lastTrackSwitchApplied = false
            persist(context)
            return
        }
        if (signature.isBlank()) {
            lastTrackSwitchApplied = true
            persist(context)
            player.trackSelectionParameters = player.trackSelectionParameters
                .buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                .build()
            // "Default" is the language preference, and it has to take effect
            // NOW. Clearing the override alone let media3 fall back to the
            // file's own default track - on a dual-audio EN/RU release the
            // first, Russian, one - until something else re-applied the
            // language: the auto-select only runs on READY, tracks-changed
            // does not re-run it, and the app never sets media3's own preferred
            // audio language. MPV's picker already re-applies its language in
            // this branch; this is the Exo half. The exact call is the one
            // [reapplyLanguageSelection] makes when the signature is blank,
            // which is also why a blank effective language ("Auto" with no
            // global default) is safe: applyLanguage returns false and leaves
            // the file's own choice alone.
            applyLanguage(player, C.TRACK_TYPE_AUDIO, effectiveAudioLanguage())
            refreshAudioTracks()
            return
        }
        val match = findTrack(player, C.TRACK_TYPE_AUDIO, signature)
        if (match == null) {
            lastTrackSwitchApplied = false
            persist(context)
            Log.i(TAG, "chosen audio track '$signature' not present in this file")
            refreshAudioTracks()
            return
        }
        lastTrackSwitchApplied = true
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setOverrideForType(TrackSelectionOverride(match.group.mediaTrackGroup, match.index))
            .build()
        // The chosen language follows the track, so the autoplay path and the
        // panel agree on what this show should sound like. Stored canonically
        // ("eng" -> "en") so the panel's language pills highlight, and so the
        // comparison against the next episode's tags is apples to apples.
        LanguageMatch.canonical(match.group.getTrackFormat(match.index).language)
            ?.let { audioLanguage = it }
        // Written AFTER the language above, never before it: [persist] carries
        // [audioLanguage], so the old write order stored the PREVIOUS language
        // together with the new pick. A show whose remembered language was still
        // "fr" from an earlier pick then kept asking for French on every later
        // episode - this pick's signature resolves while the encode matches, and
        // the moment it misses (another release of the same episode), the
        // fall-through armed French and the English pick looked ignored. The
        // pick's own language is what the show has to remember.
        persist(context)
        refreshAudioTracks()
    }

    // ── Actual tracks of the playing file ─────────────────────────────────

    /** Refreshes [audioTracks] from the live player (call when the panel opens). */
    fun refreshAudioTracks() {
        val player = playerProvider?.invoke()
        if (player == null) {
            audioTracks = emptyList()
            return
        }
        val refs = trackRefs(player, C.TRACK_TYPE_AUDIO)
        audioTracks = refs.mapIndexed { position, ref ->
            val format = ref.group.getTrackFormat(ref.index)
            AudioTrackOption(
                // The layout parts are what let a hand-picked track whose
                // language says nothing be found again in the next episode (see
                // [signatureOf]); the panel hands this signature straight back
                // to [chooseAudioTrack].
                signature = signatureOf(format, position, refs.size),
                label = labelFor(format),
                selected = ref.group.isTrackSelected(ref.index),
                language = LanguageMatch.canonical(format.language).orEmpty()
            )
        }
    }

    /**
     * Applies the language preferences to a player that is ready to be told.
     *
     * The activity runs its own automatic selection first, and that one
     * compares language tags as strings — the settings store "en" while the
     * muxer writes "eng", so it matched nothing on real files: audio kept the
     * muxer's first track (a multi-language release plays in whatever language
     * it was authored in) and a subtitle preference read as "this file has no
     * such track", which switched subtitles OFF. Both are why a language
     * setting appeared to do nothing at all.
     *
     * Safe to call more than once: each call re-states the same choice.
     */
    fun reapplyLanguageSelection(player: Player?) {
        val player = player ?: return
        // A remembered specific track beats a language (it was applied as its
        // own override), and a language pass would pick the FIRST track in
        // that language — undoing the "ENG DD+ 5.1 rather than ENG stereo"
        // choice. [applyRememberedAudioTrack] re-asserts that one instead.
        if (audioTrackSignature.isBlank()) {
            applyLanguage(player, C.TRACK_TYPE_AUDIO, effectiveAudioLanguage())
        }
        // 0. A trailer plays NO subtitle, ever (2026-12-07). Hard disable, then
        //    return: the mode, the language, a remembered track and the
        //    fall-through are all irrelevant to a trailer. Audio above still
        //    applies - a trailer's sound is ordinary playback.
        if (trailer) {
            applyLanguage(player, C.TRACK_TYPE_TEXT, "")
            return
        }
        // Subtitles, in priority order.
        //
        // 1. An explicit per-show OFF is a hard disable: the activity's own
        //    automatic pass may have armed a track from the global mode and
        //    language, and this runs after it, so skipping alone is not enough.
        if (subtitlesOff) {
            applyLanguage(player, C.TRACK_TYPE_TEXT, "")
            return
        }
        // 2. A live channel arms no subtitle on its own, ever.
        //
        // The activity already disabled the text track for this session and
        // latched the decision (NativePlayerActivity's live branch), but this
        // pass runs AFTER it on every READY: media3 fires listeners in
        // registration order, and this one is added when the view attaches the
        // player at the end of createPlayer(). So the language pass below put a
        // caption back on a channel - the live fix read as landed in the
        // activity and undid itself here. Audio above still applies (a channel's
        // language preference is a real choice), and a caption the viewer picks
        // by hand survives through [applyRememberedSubtitleTrack], which runs
        // after this call and is deliberately not skipped.
        if (live) return
        // 3. A remembered specific track is re-asserted by
        //    [applyRememberedSubtitleTrack] instead; running the language pass
        //    as well would replace it with the first track in that language.
        //    When this file does not carry it the re-assert misses, and
        //    [applySubtitleFallThrough] runs this same pick for the file then.
        if (subtitleTrackSignature.isNotBlank()) return
        applySubtitleAutoPick(player)
    }

    /**
     * The automatic subtitle pick, after the guards that belong to it: the mode
     * and the blank-preference case. Both callers share this one function - the
     * ordinary no-signature pass above and the fall-through after a remembered
     * pick missed - so the two can never drift apart.
     *
     * False when the file's own default is deliberately left in charge (mode
     * not On, or a blank preference, which is "Auto").
     */
    private fun applySubtitleAutoPick(player: Player): Boolean {
        // The mode must be On. Off must arm nothing, and Forced has already
        // chosen its track - either one is undone by a language match here.
        if (SubtitleModeRules.normalized(subtitleMode) != SubtitleModeRules.ON) return false
        // Blank subtitle preference is "Auto" with nothing configured: leave the
        // file's own default in place (subtitles off stays off, an always-on
        // track keeps playing) instead of forcing the type disabled. Never
        // invent a language here.
        val subtitle = effectiveSubtitleLanguage()
        if (subtitle.isBlank()) return false
        applyLanguage(player, C.TRACK_TYPE_TEXT, subtitle)
        return true
    }

    /**
     * Called for every player instance the playback view attaches: puts the
     * language preferences back and re-applies a remembered specific track.
     * On a live channel the text half of that pass is skipped entirely - the
     * channel's own decision belongs to the activity (see [reapplyLanguageSelection]).
     *
     * Runs at STATE_READY, and one instance at a time — the view attaches the
     * player at the END of the activity's createPlayer(), so this listener is
     * registered after the activity's and therefore runs after its automatic
     * selection, which is what lets the corrected pass win.
     */
    fun onPlayerAttached(player: Player) {
        if (wiredPlayer === player) return
        wiredPlayer = player
        rememberedTrackApplied = false
        reportedAudioMissFor = null
        rememberedSubtitleTrackApplied = false
        subtitleFallThroughApplied = false
        audioFallThroughApplied = false
        // The player may already be ready (rebuild after a source switch), in
        // which case a READY listener would never fire for this state.
        if (player.playbackState == Player.STATE_READY) applyOnReady(player)
        // Stays for the life of the player, deliberately: the activity re-runs
        // its own string-exact pass on EVERY ready transition (a rebuffer is
        // enough to trigger one), and that is what switches subtitles back off
        // after this pass fixed them. Repeating our own pass is harmless — it
        // only ever re-states the choice the user made.
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) applyOnReady(player)
            }

            /**
             * A media item REBUILT on the same player starts with no track
             * overrides at all.
             *
             * An override names a track group of the TIMELINE it was made on,
             * and a rebuilt item is a new timeline with new group objects, so
             * media3 drops every override and falls back to the muxer's own
             * default track. [KBPlayerView]'s addon-subtitle attach does exactly
             * this: `AddonSubtitles.attachTracks` downloads the batch, then
             * `setMediaItem` + `prepare()` on the LIVE player with the sidecar
             * configs added - seconds into the episode, long after the READY
             * pass picked the viewer's track.
             *
             * The per-FILE rearm below could not answer it: this is the same
             * file, so its track-list fingerprint does not change and the latches
             * are correctly left spent. "Once per file" still holds - a rebuffer
             * prepares no media item - but the file is the prepared ITEM, not
             * the player and not the track list, and one file can be prepared
             * twice in a session.
             *
             * Reported: a Paw Patrol episode with English picked in the picker
             * (both English tracks correctly labelled) started in a different
             * language every time, and the same happened to the episodes after
             * it. The pick was never wrong; it was re-stated nowhere after the
             * subtitle batch rebuilt the item, so the muxer's default played.
             */
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                rearmForRebuiltMediaItem()
                // Already ready (a rebuild that never went back through
                // BUFFERING): no READY event is coming for this state.
                if (player.playbackState == Player.STATE_READY) applyOnReady(player)
            }

            /**
             * A track list that grows after READY (a partial `[fr]` list that
             * later becomes `[fr, en]`) must re-run the pick. The fingerprint
             * guard keeps our own override from re-entering this callback.
             */
            override fun onTracksChanged(tracks: Tracks) {
                if (player.playbackState != Player.STATE_READY) return
                val audio = trackListFingerprint(player, C.TRACK_TYPE_AUDIO)
                if (audio == armedAudioTracksFor) return
                applyOnReady(player)
            }
        })
    }

    /**
     * Gives every per-file latch back for a media item prepared AGAIN on the
     * same player (see the listener's `onMediaItemTransition` in
     * [onPlayerAttached]).
     *
     * Deliberately leaves the stored choice alone: the signature and the
     * language stay exactly as the viewer set them, which is what lets the pass
     * that follows re-state them instead of picking something new. Nothing here
     * guesses a track, and a rebuffer re-arms nothing - it prepares no item.
     */
    private fun rearmForRebuiltMediaItem() {
        rememberedTrackApplied = false
        reportedAudioMissFor = null
        rememberedSubtitleTrackApplied = false
        subtitleFallThroughApplied = false
        audioFallThroughApplied = false
    }

    /** One corrected pass over a ready player: languages, then the tracks. */
    private fun applyOnReady(player: Player) {
        // BEFORE anything consults a latch: this may be a different file in the
        // same player (spec 2026-11-16).
        rearmFallThroughsForThisFile(player)
        reapplyLanguageSelection(player)
        // A remembered audio pick this file does not carry must not leave the
        // file's own default track in charge either - on a multi-audio release
        // that default is often another language entirely (see
        // [applyAudioFallThrough], and its subtitle twin below).
        if (!applyRememberedAudioTrack(player)) applyAudioFallThrough(player)
        // A remembered pick this file does not carry must not leave the file's
        // own default track in charge (see [applySubtitleFallThrough]).
        if (!applyRememberedSubtitleTrack(player)) applySubtitleFallThrough(player)
    }

    /**
     * Gives the per-FILE fall-through latches back when the player is now
     * carrying a different file from the one they were spent on (spec 2026-11-16).
     *
     * Field case (2026-11-16 07:06:50, TCL, build 336): autoplay ran E2 → E5 → E7
     * on profile/3 and E7's source was switched mid-play. The switch reused the
     * player, so neither reset that used to exist ran: the audio fall-through had
     * already fired on the first file, the Zilean file's remembered pick missed
     * like every multi-audio file's does, and the muxer's default - the Swedish
     * first track - played. `rebuilds=3` for three episodes is what named the
     * shape: the switch added no rebuild, so a once-per-player latch is
     * once-too-few.
     *
     * The same shape covers the early-READY variant: a first READY before the
     * tracks arrive runs the pass on an empty list and spends the latch, so the
     * pass with tracks never runs. An empty list is a fingerprint too, so that
     * transition rearms as well.
     *
     * The rebuffer case - the reason the latch exists - is untouched: the same
     * file re-reads the same list, nothing changes, and the fall-through does not
     * re-run under a viewer (S3). The invariant is "at most once per FILE", not
     * "once per player".
     */
    private fun rearmFallThroughsForThisFile(player: Player) {
        val audio = trackListFingerprint(player, C.TRACK_TYPE_AUDIO)
        if (audio != armedAudioTracksFor) {
            armedAudioTracksFor = audio
            audioFallThroughApplied = false
            // F4: the miss line follows the file too. A second file's miss in the
            // same player is exactly what the paste could not show.
            reportedAudioMissFor = null
        }
        val text = trackListFingerprint(player, C.TRACK_TYPE_TEXT)
        if (text != armedTextTracksFor) {
            armedTextTracksFor = text
            subtitleFallThroughApplied = false
        }
    }

    /**
     * This file's tracks of [type] as one string, for telling files apart.
     *
     * Finer than the `language#position` log layout on purpose: the stored pick
     * it decides a miss for is `language|codecs|channels|index|trackCount`, so a
     * file whose languages match another's but whose codecs or channel counts do
     * not must still count as a new file. Position in the list is the index, and
     * the list length is the track count.
     */
    private fun trackListFingerprint(player: Player, type: Int): String {
        val tracks = mutableListOf<String>()
        for (group in player.currentTracks.groups) {
            if (group.type != type) continue
            for (i in 0 until group.length) {
                val format = group.getTrackFormat(i)
                tracks += "${format.language ?: "untagged"}|" +
                    "${format.sampleMimeType ?: "-"}|${format.channelCount}"
            }
        }
        return if (tracks.isEmpty()) "no tracks" else tracks.joinToString(", ")
    }

    /**
     * Falls through to the automatic pick when a remembered subtitle pick
     * existed but did not resolve in THIS file.
     *
     * Field case (2026-11-13, phone, ExoPlayer): the stored pick is a positional
     * fingerprint of the track in the file it was made on
     * (`language|codecs|channels|index|trackCount`), and the episodes of one show
     * do not all lay their subtitles out the same way. The re-assert was an exact
     * match or nothing: it missed, armed nothing, and the player's own default
     * took over - which is the file's default-flagged track, very often the
     * bitmap that sits first in the list. A miss now falls through to the same
     * auto-pick the no-signature path takes: a fresh decision from this file's
     * own tracks, not a guess from a stale position.
     *
     * Every guard is load-bearing:
     *  - only after a MISS with a non-blank stored signature. No signature is the
     *    ordinary path, whose auto-pick already ran earlier in this same pass;
     *  - only once per FILE: a rebuffer's READY must not re-run it, while a new
     *    player (source switch, rebuild) - or a source switch INSIDE the same
     *    player, which is what build 336 got wrong - gets its own pass
     *    ([rearmFallThroughsForThisFile], spec 2026-11-16);
     *  - never over a hand pick this session: [chooseSubtitleTrack] marks the
     *    re-assert as used, and that pick sticks (the E-F1 latch discipline);
     *  - Off and live arm nothing here, a mode that is not On arms nothing, and
     *    a blank preference stays "Auto" - the file's default left in place.
     *
     * The stored signature is NOT cleared on a miss: it is per show, and a miss
     * in this file does not prove it wrong for the next one, which may share the
     * layout it was written from. [rememberedSubtitleTrackApplied] also stays
     * false, so a retry with late-arriving tracks can still apply it.
     */
    private fun applySubtitleFallThrough(player: Player) {
        if (subtitleTrackSignature.isBlank()) return
        if (subtitleFallThroughApplied) return
        // A hand pick this session sets that latch without applying anything.
        if (rememberedSubtitleTrackApplied) return
        if (subtitlesOff) return
        if (live) return
        if (trailer) return
        if (SubtitleModeRules.normalized(subtitleMode) != SubtitleModeRules.ON) return
        if (effectiveSubtitleLanguage().isBlank()) return
        subtitleFallThroughApplied = true
        Log.i(
            TAG,
            "remembered subtitle track '${subtitleTrackSignature}' did not match this file's " +
                "${textTrackLayout(player)}; fell through to auto-pick"
        )
        applySubtitleAutoPick(player)
    }

    /** This file's subtitle tracks as `language#position`, for the fall-through log. */
    private fun textTrackLayout(player: Player): String {
        val tracks = mutableListOf<String>()
        for (group in player.currentTracks.groups) {
            if (group.type != C.TRACK_TYPE_TEXT) continue
            for (i in 0 until group.length) {
                tracks += "${group.getTrackFormat(i).language ?: "untagged"}#${tracks.size}"
            }
        }
        return if (tracks.isEmpty()) {
            "no text tracks"
        } else {
            "${tracks.size} text tracks [${tracks.joinToString(", ")}]"
        }
    }

    /**
     * Falls through to the language pass when a remembered audio pick existed but
     * did not resolve in THIS file.
     *
     * Field case (2026-11-14, phone, ExoPlayer): PAW Patrol came up in French
     * although the file carries English and the language is set to English. The
     * pick had been made by hand on an earlier episode, and the episodes of one
     * show do not lay their audio tracks out identically - the stored pick is the
     * same positional fingerprint the subtitle side uses
     * (`language|codecs|channels|index|trackCount`), so two files later it missed.
     * [reapplyLanguageSelection] had already skipped the language pass on purpose
     * (a remembered track must beat "the first English track", or "ENG DD+ 5.1"
     * collapses to "ENG stereo"), and nothing followed the miss - so the muxer's
     * own default track, the French one that sits first, played.
     *
     * This is [applySubtitleFallThrough]'s mirror, guard for guard, because the
     * two memories fail in exactly the same way. The pick it runs is the very
     * call [reapplyLanguageSelection] makes when no track is remembered: the
     * language pass. That pass is also the "avoid known-wrong" step F1 asks for -
     * when no track in the file names the preferred language, [applyLanguage]
     * takes the first track NOT known to be the wrong one
     * ([LanguageMatch.fallbackTrackIndex]), so an untagged track can still win
     * over one tagged in another language.
     *
     * Every guard is load-bearing:
     *  - only after a MISS with a non-blank stored signature. No signature is the
     *    ordinary path, whose language pass already ran earlier in this pass;
     *  - only once per FILE: a rebuffer's READY must not re-run it, while a new
     *    player (source switch, rebuild) - or a source switch INSIDE the same
     *    player, which is what build 336 got wrong - gets its own pass
     *    ([rearmFallThroughsForThisFile], spec 2026-11-16);
     *  - never over a hand pick this session: [chooseAudioTrack] marks the
     *    re-assert as used ([rememberedTrackApplied]), so that pick sticks (the
     *    E-F1 latch discipline);
     *  - a blank preferred language is "Auto" with nothing configured, and the
     *    file's own default is deliberately left in charge - exactly as the
     *    ordinary path leaves it;
     *  - live is NOT skipped here, unlike subtitles: a channel's audio language is
     *    a real choice, and [reapplyLanguageSelection] applies it too.
     *
     * The stored signature is NOT cleared on a miss: it is per show, and a miss in
     * this file does not prove it wrong for the next one, which may share the
     * layout it was written from. [rememberedTrackApplied] also stays false, so a
     * retry with late-arriving tracks can still apply it - and that exact pick
     * then wins over this pass. The miss itself is already reported once per file
     * by [applyRememberedAudioTrack] ([noteAudioMemoryMiss]); this adds no second
     * report, only the log line.
     */
    private fun applyAudioFallThrough(player: Player) {
        if (audioTrackSignature.isBlank()) return
        if (audioFallThroughApplied) return
        // A hand pick this session sets that latch without applying anything.
        if (rememberedTrackApplied) return
        val language = effectiveAudioLanguage()
        // "Auto" with no global default: leave the file's own choice alone, the
        // same refusal [applyLanguage] makes for audio.
        if (language.isBlank()) return
        Log.i(
            TAG,
            "remembered audio track '${audioTrackSignature}' did not match this file's " +
                "${audioTrackLayout(player)}; fell through to '$language'"
        )
        // Latch only after a track was actually chosen: a partial list that
        // had nothing to pick must not spend the pass before the rest arrives.
        if (applyLanguage(player, C.TRACK_TYPE_AUDIO, language)) {
            audioFallThroughApplied = true
        }
    }

    /** This file's audio tracks as `language#position`, for the fall-through log. */
    private fun audioTrackLayout(player: Player): String {
        val tracks = mutableListOf<String>()
        for (group in player.currentTracks.groups) {
            if (group.type != C.TRACK_TYPE_AUDIO) continue
            for (i in 0 until group.length) {
                tracks += "${group.getTrackFormat(i).language ?: "untagged"}#${tracks.size}"
            }
        }
        return if (tracks.isEmpty()) {
            "no audio tracks"
        } else {
            "${tracks.size} audio tracks [${tracks.joinToString(", ")}]"
        }
    }

    /** Log of what the file actually carries, for a language that missed. */
    private fun logTracks(player: Player, type: Int) {
        val tags = mutableListOf<String>()
        for (group in player.currentTracks.groups) {
            if (group.type != type) continue
            for (i in 0 until group.length) {
                tags.add(group.getTrackFormat(i).language ?: "(none)")
            }
        }
        Log.i(TAG, "track type $type carries ${tags.joinToString(", ").ifBlank { "nothing" }}")
    }

    /**
     * Applies the remembered track if this file carries it. True when applied.
     *
     * A miss now says so, once per file, to the diagnostics report as well as
     * logcat: a stored signature that resolved to nothing used to be completely
     * silent, which is why "the picked track is ignored on the next episode"
     * arrived with no evidence trail at all (see [noteAudioMemoryMiss]).
     */
    private fun applyRememberedAudioTrack(player: Player?): Boolean {
        if (player == null) return false
        val signature = audioTrackSignature
        if (signature.isBlank() || rememberedTrackApplied) return false
        val refs = trackRefs(player, C.TRACK_TYPE_AUDIO)
        val tracks = refs.map { identityOf(it) }
        val position = resolveSignature(signature, tracks)
        val match = position?.let { refs[it] }
        if (match == null) {
            if (reportedAudioMissFor != signature) {
                reportedAudioMissFor = signature
                noteAudioMemoryMiss(signature, tracks)
            }
            return false
        }
        rememberedTrackApplied = true
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setOverrideForType(TrackSelectionOverride(match.group.mediaTrackGroup, match.index))
            .build()
        val chosen = LanguageMatch.canonical(tracks[position].language) ?: "untagged"
        PlaybackSessionTrace.note(
            AudioLanguageGuard.tracksTrace(
                tracks = audioTracksTrace(player),
                chosen = chosen,
                seat = position,
                reason = rememberedReason(signature, tracks[position]),
                stored = signature
            )
        )
        Log.i(TAG, "re-applied remembered audio track '$signature'")
        return true
    }

    /**
     * Applies the remembered subtitle track if this file carries it. True when
     * applied. Mirrors [applyRememberedAudioTrack]: a hand-picked subtitle row
     * (SDH, forced, a second language) is not the first track the language pass
     * would pick, so it has to be re-stated once per player instance.
     *
     * False on a miss, deliberately without setting the latch: the caller falls
     * through to the auto-pick for THIS file ([applySubtitleFallThrough]), and a
     * later READY with tracks that arrived late can still apply the remembered
     * one, which then wins.
     */
    private fun applyRememberedSubtitleTrack(player: Player?): Boolean {
        if (player == null) return false
        // A trailer arms nothing here: there is no remembered pick, and nothing
        // may put text on the file (2026-12-07).
        if (trailer) return false
        val signature = subtitleTrackSignature
        if (signature.isBlank() || rememberedSubtitleTrackApplied) return false
        val match = findTrack(player, C.TRACK_TYPE_TEXT, signature) ?: return false
        rememberedSubtitleTrackApplied = true
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(TrackSelectionOverride(match.group.mediaTrackGroup, match.index))
            .build()
        Log.i(TAG, "re-applied remembered subtitle track '$signature'")
        return true
    }

    /**
     * The first audio track not known to be the wrong language, or null when
     * every track names a language and none of them is [language].
     * [LanguageMatch.fallbackTrackIndex] does the deciding; this only carries
     * the way back to the media3 objects.
     */
    private fun fallbackAudioTrack(player: Player, language: String): TrackRef? {
        // G4: commentary/descriptive tracks are never an auto-arm fallback.
        val refs = trackRefs(player, C.TRACK_TYPE_AUDIO).filter {
            SystemCaptionRules.isMainAudioLabel(
                audioTrackLabel(it.group.getTrackFormat(it.index))
            )
        }
        val position = LanguageMatch.fallbackTrackIndex(
            refs.map { it.group.getTrackFormat(it.index).language },
            language
        ) ?: return null
        return refs[position]
    }

    /** A track inside one of the player's groups. */
    private data class TrackRef(val group: Tracks.Group, val index: Int)

    /** Every track of [type], in player order, with its position among them. */
    private fun trackRefs(player: Player, type: Int): List<TrackRef> =
        player.currentTracks.groups
            .filter { it.type == type }
            .flatMap { group -> (0 until group.length).map { TrackRef(group, it) } }

    /**
     * The facts about one track that a stored signature is matched against.
     * Split out from the media3 objects so the matching itself can be pinned by
     * a test without a player: see [resolveSignature].
     */
    internal data class TrackIdentity(
        val language: String?,
        val codecs: String,
        val channels: Int,
        /**
         * The track's own title, when the container gives one. Only the
         * subtitle fallback reads it (see the kind-ranked tier in
         * [resolveSignature]); audio identity never does.
         */
        val title: String? = null,
        /** Container forced flag; read by the shared ranking table (G2/G5). */
        val forced: Boolean = false
    )

    /**
     * A stored track signature, split into its fields. The last two are the
     * layout a hand-picked track was remembered with; a signature written
     * before they existed has neither (see [signatureOf]).
     */
    internal data class StoredSignature(
        val language: String,
        val codecs: String,
        val channels: Int,
        val index: Int?,
        val trackCount: Int?
    )

    /**
     * AUDIO MEMORY PARITY (spec 2026-11-14) - the behaviour table BOTH engines
     * must satisfy, pinned row by row by [AudioMemoryParityContractTest].
     *
     * The two engines carry parallel shells over this one resolver (Exo:
     * `applyOnReady` / `reapplyLanguageSelection` / `applyRememberedAudioTrack`;
     * MPV: `MpvPlayerActivity`'s file-open re-apply block and
     * `MpvPlayerView.applyRememberedAudioTrack`), and they had already drifted
     * once: the fall-through existed on MPV and not on Exo, which is how PAW
     * Patrol came up in French two episodes after an English pick. What was
     * shared all along was never the shell - it was this resolver. So the shells
     * are pinned together, and a behaviour change to either one updates that
     * test first; a change without a test change is a review failure.
     *
     *  1. A stored pick that resolves applies exactly - the picked "ENG DD+ 5.1
     *     rather than ENG stereo" is not flattened to the first English track.
     *  2. A stored pick that MISSES this file falls through to the language pass
     *     for THIS file (Exo: [applyAudioFallThrough]; MPV: the
     *     `audioTrackSignature.isBlank() || !applyRememberedAudioTrack(...)` arm
     *     in its file-open re-apply). The fall-through language is the stored
     *     signature's own canonical language first, then the per-title language,
     *     then the global preference (LanguageMatch.playbackLanguage).
     *     Audio picks also have a language-only tier after Loose and before
     *     Position, so a re-encode that changes both codec and channels still
     *     lands on the stored language.
     *  3. A miss never deletes the pick; a later file that carries it re-applies
     *     it.
     *  4. A manual pick applies immediately and exactly, and no language pass
     *     second-guesses it for the rest of the session. Its own language is
     *     what the show then remembers ([chooseAudioTrack] here, MPV's
     *     `chooseAudioTrackById`), so the pick still means English after the
     *     signature stops resolving on a later encode.
     *  5. "Default" clears the signature and applies the language at once.
     *  6. No signature -> the language pass runs, with the avoid-known-wrong
     *     fallback ([LanguageMatch.fallbackTrackIndex]) when no track in the file
     *     names the preferred language.
     *  7. The same pick is visible across engines: one store, one key derivation
     *     ([com.kennyb1201.kbstream.data.player.PlayerTitlePrefs.titleKeyFor]).
     *  8. A missed SUBTITLE pick falls through to the auto-pick on both engines
     *     ([applySubtitleFallThrough]; MPV's `fallThroughToSubtitleAutoPick`).
     *  9. A file PREPARED AGAIN on the same player (the addon-subtitle batch's
     *     `setMediaItem` + `prepare()`) is a new timeline with no overrides on
     *     it, so the pick is stated again rather than left to the muxer's
     *     default ([rearmForRebuiltMediaItem], from the player listener).
     * 10. A track list that arrives AFTER the engine's open pass is acted on,
     *     not left as the engine's own default: MPV re-runs its file-open pass
     *     on the `track-list` change (`onTrackListChanged`), and Exo's READY
     *     pass owns the same case because its latches are per prepared item.
     *
     * Which of [tracks] a stored [signature] means, or null when none does.
     *
     * 1. Exact: the same language, codec and channel count — and, for a
     *    signature that carries them, the same position in a file of the same
     *    size. A legacy three-field signature matches on its three fields.
     * 2. Identity: the same three fields the pick named, wherever the track
     *    now SITS. This is the tier a codec-distinguished pick always answered:
     *    on a dual-audio file whose tracks are untagged (Russian AC-3, English
     *    MP3), the pick is the only evidence of which one the viewer wanted, and
     *    the next episode's encode — same show, different release — may order
     *    them the other way. Exact bakes the old position into the compared
     *    string, so it misses on that flip; the position tier then re-selects
     *    the seat, which is now the OTHER track. Identity asks the question the
     *    pick actually answered ("find this codec, wherever it is") and is
     *    positive evidence, strictly stronger than the seat guess it precedes.
     *    It can never select a track naming a different language: language is
     *    one of its three fields, and a blank matches blank through the same
     *    string build Exact already trusts.
     *
     *    True twins (two tracks with the same three fields) go to the stored
     *    position when it is one of the matches and the file is still the same
     *    size; otherwise the first match.
     *
     *    AUDIO only ([allowIdentity]): the subtitle memory's contract is
     *    deliberately unchanged - a stale positional subtitle signature arms
     *    nothing rather than a first-of-three guess, and subtitle identity is
     *    already the language pass's job. Nothing about the audio report touched
     *    subtitles, and this tier exists for audio picks that name a codec the
     *    language pass cannot see.
     * 3. Loose: the same language and channel count. The codec string is what
     *    changes between two remuxes of the same audio ("ec-3" vs "eac3").
     * 4. Position: the last resort for a hand-picked track that names no
     *    language at all — a dual-audio EN/RU release with untagged tracks has
     *    no language to match on, so "the second audio track" is all that
     *    survives to the next episode. Only when the file has the same number
     *    of tracks, so the position still means the same thing, and only onto a
     *    track that does not NAME a different language: that one is known-wrong,
     *    and a guess at a known-wrong track is the one thing this path never
     *    does.
     */
    internal fun resolveSignature(
        signature: String,
        tracks: List<TrackIdentity>,
        allowIdentity: Boolean = true,
        /**
         * Text tracks only: before the blind seat guess, take the most complete
         * KIND in the stored language (SDH > regular > forced > commentary/MT),
         * which is MPV's ranked-subtitle rule on this engine's side of the
         * bridge. A subtitle pick is about a LANGUAGE and a KIND - the seat is
         * only ever the last resort for a pick whose language says nothing.
         */
        rankFallbackByKind: Boolean = false,
        /** G3/G5: shared hearing-impaired preference for the kind fallback. */
        hearingPreference: String = HearingPreferenceRules.DEFAULT
    ): Int? {
        // 1. Exact. Deliberately independent of parsing: a signature whose
        //    channel count is not a number still names a track by its tag.
        tracks.forEachIndexed { position, track ->
            val exact = signatureOf(track.language, track.codecs, track.channels, position, tracks.size)
            if (exact == signature) return position
            if (signatureOf(track.language, track.codecs, track.channels) == signature) return position
        }

        val stored = parseSignature(signature) ?: return null

        // 2. Identity: the pick's own three fields, position ignored. Audio
        //    only - see the tier's note above.
        val identity = signatureOf(stored.language, stored.codecs, stored.channels)
        val identityMatches = if (!allowIdentity) {
            emptyList<Int>()
        } else {
            tracks.indices.filter { position ->
                signatureOf(
                    tracks[position].language,
                    tracks[position].codecs,
                    tracks[position].channels
                ) == identity
            }
        }
        if (identityMatches.size > 1) {
            // Not a miss - a TIE. The pick named a codec two tracks of this
            // file both carry, so the seat is what decides, and a report that
            // says only "re-applied" cannot tell this from a clean match. Same
            // shape as the miss line, so one reading covers both.
            noteAudioMemoryTie(signature, identityMatches.size, tracks)
        }
        if (identityMatches.isNotEmpty()) {
            // Twins: the seat still decides, but only while it is one of the
            // tracks that actually carries the picked identity.
            val seat = stored.index
            return if (
                seat != null && stored.trackCount == tracks.size && seat in identityMatches
            ) {
                seat
            } else {
                identityMatches.first()
            }
        }

        // 3. Loose.
        if (stored.channels > 0) {
            tracks.forEachIndexed { position, track ->
                if (
                    LanguageMatch.matches(stored.language, track.language) &&
                    stored.channels == track.channels
                ) {
                    return position
                }
            }
        }

        // 3b. Language-only (audio): Loose preferred channels, but when the
        //     encode changed both codec and channels the stored language still
        //     names the track the viewer chose. First track in that language,
        //     same first-match tie-break as the language pass. Untagged/und
        //     stored picks match nothing here and keep the Position rule below.
        if (allowIdentity) {
            tracks.forEachIndexed { position, track ->
                if (LanguageMatch.matches(stored.language, track.language)) return position
            }
        }

        // 4. Kind-ranked fallback (text only): the pick's own language is here,
        //    but neither its layout nor its codec survived this encode. A
        //    subtitle memory stores no channels (0), so the loose tier can never
        //    fire for one - which is why the seat used to be the only answer,
        //    landing the viewer on a forced / signs track on a reshuffled file.
        //    Take the most complete kind in the stored language instead.
        if (rankFallbackByKind) {
            val sameLanguage = tracks.indices.filter { position ->
                LanguageMatch.matches(stored.language, tracks[position].language)
            }
            val best = sameLanguage.minWithOrNull(
                compareBy(
                    { position ->
                        subtitleKindRank(
                            tracks[position].title,
                            tracks[position].forced,
                            hearingPreference
                        )
                    },
                    { it }
                )
            )
            if (best != null) return best
        }

        // 5. Position.
        val position = stored.index
        if (position != null && stored.trackCount == tracks.size && position in tracks.indices) {
            val candidate = tracks[position]
            val knownWrong = LanguageMatch.canonical(candidate.language) != null &&
                !LanguageMatch.matches(stored.language, candidate.language)
            if (!knownWrong) return position
        }
        return null
    }

    /**
     * Identity of one track across sources, through [resolveSignature]: exact
     * match first, then the pick's own three fields, then language + channels,
     * then the remembered position.
     */
    private fun findTrack(player: Player, type: Int, signature: String): TrackRef? {
        val refs = trackRefs(player, type)
        val position = resolveSignature(
            signature = signature,
            tracks = refs.map { identityOf(it) },
            allowIdentity = type == C.TRACK_TYPE_AUDIO,
            // Subtitles only: the fallback before the seat guess is the most
            // complete kind in the stored language, not whichever track the
            // seat happens to be now (see the kind-ranked tier).
            rankFallbackByKind = type == C.TRACK_TYPE_TEXT,
            hearingPreference = hearingPreference
        ) ?: return null
        return refs[position]
    }

    private fun identityOf(ref: TrackRef): TrackIdentity {
        val format = ref.group.getTrackFormat(ref.index)
        return TrackIdentity(
            language = format.language,
            // Same fallback the written signature uses: an empty `codecs` is
            // the Matroska norm, not "the track has no codec".
            codecs = format.codecs?.takeIf { it.isNotBlank() }
                ?: format.sampleMimeType.orEmpty(),
            channels = format.channelCount,
            title = format.label,
            forced = format.selectionFlags and C.SELECTION_FLAG_FORCED != 0
        )
    }

    /**
     * Splits a stored signature. Every signature carries the first three fields;
     * the two after them are the layout a manual pick added, and an older
     * three-field signature simply has neither. Null when the identity itself
     * cannot be read — which leaves only the exact match above.
     */
    /** Why a remembered pick resolved to [track], for the audio-lang trace line. */
    internal fun rememberedReason(signature: String, track: TrackIdentity): String {
        val parsed = parseSignature(signature) ?: return "remembered"
        val languageMatches = LanguageMatch.matches(parsed.language, track.language)
        if (!languageMatches) return "position"
        val sameChannels = parsed.channels > 0 && parsed.channels == track.channels
        if (!sameChannels) return "language-tier"
        val sameCodec = signatureCodecOf(parsed.codecs) == signatureCodecOf(track.codecs)
        return if (sameCodec) "exact" else "loose"
    }

    internal fun parseSignature(signature: String): StoredSignature? {
        val parts = signature.split('|')
        if (parts.size < 3) return null
        return StoredSignature(
            language = parts[0],
            codecs = parts[1],
            channels = parts[2].toIntOrNull() ?: return null,
            // A tail this cannot read reads as absent rather than as
            // corruption: the identity fields alone still resolve the track.
            index = parts.getOrNull(3)?.toIntOrNull()?.takeIf { it >= 0 },
            trackCount = parts.getOrNull(4)?.toIntOrNull()?.takeIf { it > 0 }
        )
    }

    /**
     * How complete a subtitle track's KIND is, most complete first.
     *
     * 0 SDH, 1 an ordinary full translation, 2 forced / signs, 3 commentary or a
     * machine translation. The same order [SubtitleTrackRules.choose] arms
     * subtitles in and MPV's `rankedSubtitleMatch` applies, so the fallback here
     * cannot disagree with the initial selection about a file carrying several
     * tracks in one language.
     */
    internal fun subtitleKindRank(
        title: String?,
        forced: Boolean = false,
        hearingPreference: String = HearingPreferenceRules.DEFAULT
    ): Int = SubtitleRankingTable.kindRank(
        forced = forced,
        kinds = SubtitleKindRules.of(title).toSet(),
        preference = hearingPreference
    )

    /**
     * The one sentence a remembered-track miss writes, in whichever engine it
     * happened.
     *
     * Shape is shared rather than copied so the two engines cannot drift into
     * two different reports for one fault: the stored signature first (what the
     * viewer picked, as it was written down), then the file's actual audio
     * track identities in player order. On the reported dual-audio file that
     * reads as `stored=|mp3|2|1|2 file=[|ac3|2, |mp3|2]` - enough to see at once
     * whether the pick is absent from this encode, present at another seat, or
     * present but with a changed codec string.
     *
     * Never a URL, a title or a stream name: signatures are language/codec/
     * channel facts only, which is what makes this safe on a report that gets
     * pasted into a chat.
     */
    internal fun audioMemoryMissLine(
        signature: String,
        tracks: List<TrackIdentity>
    ): String {
        val file = tracks.joinToString(", ") { track ->
            signatureOf(track.language, track.codecs, track.channels)
        }
        return "track-memory: audio miss stored=$signature " +
            "file=[${file.ifBlank { "none" }}]"
    }

    /**
     * Reports a miss to logcat and to the diagnostics report.
     *
     * Called by BOTH engines (this bridge and [MpvPlayerView]) so a capture says
     * the same thing whichever one was playing - the failure this exists for
     * happened on one engine at a time and read as silence on both.
     */
    internal fun noteAudioMemoryMiss(
        signature: String,
        tracks: List<TrackIdentity>
    ) {
        val line = audioMemoryMissLine(signature, tracks)
        Log.i(TAG, line)
        PlaybackSessionTrace.note(line)
    }

    /**
     * The sentence a TIE writes: the identity tier matched more than one track,
     * so the remembered seat is what chose. Same shape as the miss line, and
     * written to the same places, because the question a report asks is the same
     * one - "why did it pick THAT track?" - and "it matched twice" is a
     * different answer from "it matched nothing".
     */
    internal fun audioMemoryTieLine(
        signature: String,
        matches: Int,
        tracks: List<TrackIdentity>
    ): String {
        val file = tracks.joinToString(", ") { track ->
            signatureOf(track.language, track.codecs, track.channels)
        }
        return "track-memory: audio tie stored=$signature matches=$matches " +
            "file=[${file.ifBlank { "none" }}]"
    }

    private fun noteAudioMemoryTie(
        signature: String,
        matches: Int,
        tracks: List<TrackIdentity>
    ) {
        // Trace only, no logcat: this fires on the resolution path, which the
        // signature tests call directly, and the trace is where a playback
        // report is read from anyway.
        PlaybackSessionTrace.note(audioMemoryTieLine(signature, matches, tracks))
    }

    /**
     * Stable-ish identity of a track, stored per show. Language, codec and
     * channel count — not an index, because the same show on another source (or
     * the next episode) orders its tracks differently.
     *
     * A manually picked track adds `|index|trackCount`: its position among the
     * file's tracks of that type and how many there were. That is the last
     * resort [resolveSignature] has for a track whose language says nothing —
     * there is no language to match on, and the position is then the only thing
     * that survives to the next episode.
     */
    fun signatureOf(format: Format, index: Int? = null, trackCount: Int? = null): String =
        signatureOf(
            language = format.language,
            // media3's Matroska/FFmpeg paths leave `codecs` empty for
            // essentially every audio track, which collapsed the identity of
            // every untagged track in a file to one signature and silently
            // re-selected the wrong language on the next episode. The sample
            // MIME type is what the label has always fallen back to (see
            // [audioTrackLabel]); the signature now does the same.
            codecs = format.codecs?.takeIf { it.isNotBlank() } ?: format.sampleMimeType,
            channelCount = format.channelCount,
            index = index,
            trackCount = trackCount
        )

    /** The same, from the fields — so the format of a signature can be pinned
     *  by a test without building a media3 [Format]. */
    internal fun signatureOf(
        language: String?,
        codecs: String?,
        channelCount: Int,
        index: Int? = null,
        trackCount: Int? = null
    ): String {
        val rawLanguage = language?.trim().orEmpty()
        val canonicalLanguage = LanguageMatch.canonical(rawLanguage) ?: rawLanguage.lowercase()
        val parts = mutableListOf(
            canonicalLanguage,
            // One vocabulary for both engines: libmpv's `ac3` and media3's
            // `audio/ac3` are the same track, and a pick made on one engine has
            // to identity-match it on the other (see [signatureCodecOf]).
            signatureCodecOf(codecs),
            if (channelCount > 0) channelCount.toString() else "0"
        )
        // Both parts or neither: a position with no track count cannot be
        // checked against the next file, and is then worse than absent.
        if (index != null && trackCount != null && trackCount > 0 && index in 0 until trackCount) {
            parts += index.toString()
            parts += trackCount.toString()
        }
        return parts.joinToString("|")
    }

    /** Panel label for one audio track — see [audioTrackLabel]. */
    fun labelFor(format: Format): String = audioTrackLabel(format)

    fun chooseSubtitleLanguage(context: Context, code: String) {
        // Kids profiles keep the subtitle language locked while style and
        // offset controls stay free (Batch I5 / B5 gate).
        if (isKidsProfile()) return
        subtitleLanguage = canonicalLanguageCode(code)
        // A language choice means "any track in this language": drop both the
        // per-show OFF and the more specific track choice so the three cannot
        // disagree.
        subtitlesOff = false
        subtitleTrackSignature = ""
        persist(context)
        applySubtitleLanguage?.invoke(code.ifBlank { globalSubtitleLanguage })
    }

    /**
     * The picker's OFF row: an explicit per-show "no subtitles", applied now and
     * remembered, so the ready-time language pass cannot turn them back on.
     * Unlike "Auto" (a blank language) this survives the global mode's language
     * rules.
     */
    fun chooseSubtitlesOff(context: Context) {
        lastTrackSwitchApplied = true
        subtitlesOff = true
        subtitleTrackSignature = ""
        persist(context)
        val player = playerProvider?.invoke() ?: return
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
    }

    /**
     * An external subtitle file (device, online, addon) is now the active
     * subtitle. It clears a remembered per-show OFF so the panel paints the
     * sidecar state and the next open does not keep the show off. The show's
     * embedded track signature is left alone: a sidecar belongs to one video.
     */
    fun markExternalSubtitleSelected(context: Context) {
        if (!subtitlesOff) return
        subtitlesOff = false
        persist(context)
    }

    /**
     * Picks one specific subtitle track from the picker, applies it now, and
     * remembers it for the show. Mirrors [chooseAudioTrack]: the ready-time
     * language pass would otherwise replace it with the first track in the
     * preferred language (the "my subtitle pick reverted" report).
     */
    fun chooseSubtitleTrack(context: Context, signature: String) {
        onManualSubtitlePick?.invoke()
        val player = playerProvider?.invoke()
        subtitlesOff = false
        subtitleTrackSignature = signature
        rememberedSubtitleTrackApplied = true
        val match = player?.let { findTrack(it, C.TRACK_TYPE_TEXT, signature) }
        // The picked track's own language follows the pick, exactly as an
        // audio pick does: when the next episode lays its tracks out
        // differently and this signature misses, the fall-through asks for the
        // language the viewer actually chose rather than the old preference.
        val pickedLanguage = match
            ?.let { LanguageMatch.canonical(it.group.getTrackFormat(it.index).language) }
            ?: parseSignature(signature)?.language
                ?.takeIf { it.isNotBlank() && it != "und" && it != "unknown" }
                ?.let { LanguageMatch.canonical(it) ?: it }
        if (!pickedLanguage.isNullOrBlank()) {
            subtitleLanguage = canonicalLanguageCode(pickedLanguage)
        }
        persist(context)
        if (player == null) {
            lastTrackSwitchApplied = false
            return
        }
        if (match == null) {
            lastTrackSwitchApplied = false
            Log.i(TAG, "chosen subtitle track '$signature' not present in this file")
            return
        }
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(TrackSelectionOverride(match.group.mediaTrackGroup, match.index))
            .build()
        lastTrackSwitchApplied = true
    }

    /**
     * Batch H6: the picker's Auto row returns to ranked subtitle selection,
     * clearing the manual track and OFF memory without changing the language
     * preference. Applies the ranked choice now through the same table.
     */
    fun chooseSubtitleAuto(context: Context): Boolean {
        val player = playerProvider?.invoke()
        subtitlesOff = false
        subtitleTrackSignature = ""
        persist(context)
        if (player == null) {
            lastTrackSwitchApplied = false
            return false
        }
        val applied = applyLanguage(player, C.TRACK_TYPE_TEXT, effectiveSubtitleLanguage())
        lastTrackSwitchApplied = applied
        return applied
    }

    fun chooseAudioDelay(context: Context, ms: Int) {
        val clamped = ms.coerceIn(-AudioDelayProcessor.MAX_MS, AudioDelayProcessor.MAX_MS)
        audioDelayMs = clamped
        persist(context)
        applyAudioDelay?.invoke(clamped)
    }

    fun chooseSubtitleOffset(context: Context, ms: Int) {
        val clamped = ms.coerceIn(-10_000, 10_000)
        subtitleOffsetMs = clamped
        persist(context)
        applySubtitleOffset?.invoke(clamped)
    }

    /** Drops this title's remembered choices and goes back to the defaults. */
    fun forgetTitle(context: Context) {
        PlayerTitlePrefs.forget(context, titleKey)
        audioLanguage = ""
        subtitleLanguage = ""
        audioTrackSignature = ""
        subtitlesOff = false
        subtitleTrackSignature = ""
        audioDelayMs = 0
        subtitleOffsetMs = 0
        audioDownmix = -1
        audioDialogueBoost = -1
        audioVolumeBoostDb = -1
        applyAudioDelay?.invoke(0)
        applySubtitleOffset?.invoke(0)
        applyAudioLanguage?.invoke(globalAudioLanguage)
        applySubtitleLanguage?.invoke(globalSubtitleLanguage)
        publishAudioTuning(context)
    }

    private fun persist(context: Context) {
        val key = titleKey ?: return
        // The aspect override is written by the player's own aspect control
        // (it is not bridge state), so carry whatever is already stored
        // through this write instead of resetting it to "follow global" on
        // the next track change.
        val storedAspect = PlayerTitlePrefs.get(context, key)?.aspectRatio ?: -1
        PlayerTitlePrefs.remember(
            context = context,
            key = key,
            prefs = PlayerTitlePrefs.Prefs(
                audioLang = audioLanguage,
                subtitleLang = subtitleLanguage,
                subtitleOff = subtitlesOff,
                subtitleTrackSignature = subtitleTrackSignature,
                subtitleOffsetMs = subtitleOffsetMs,
                audioDelayMs = audioDelayMs,
                audioTrackSignature = audioTrackSignature,
                audioDownmix = audioDownmix,
                audioDialogueBoost = audioDialogueBoost,
                audioVolumeBoostDb = audioVolumeBoostDb,
                aspectRatio = storedAspect
            )
        )
    }

    // ── Player-side helpers (called from the registered appliers) ──────────

    /**
     * The track the language pass would arm for [type], or null when the file
     * carries nothing [language] matches.
     *
     * For text tracks a track this engine cannot draw is skipped rather than
     * armed. A bitmap track in a format this engine does not draw (see
     * [SubtitleTrackRules.bitmapRenderable] - PGS draws here, VobSub and DVB
     * still do not) draws nothing when armed and raises nothing: there is no
     * exception to trip the decoder ladder and nothing is logged either, which
     * is the "options listed, none display" failure. The answer is the same one
     * the picker rows already give ([SubtitleTrackRules.cannotDrawNote]), so the
     * language pass and the rows cannot disagree about which tracks are dead -
     * which is also why a format whose flag is ON is armed by this pass exactly
     * like any text track, with no special case here. Skipping leaves the
     * caller's "no track in this language" path to decide what happens next
     * (the activity's NeedsMpv handoff, the OpenSubtitles fetch) instead of
     * leaving a dead override behind.
     *
     * An UNTAGGED text track is considered, behind the language-tagged ones
     * (see the text branch): a rip whose tracks state no language at all is the
     * common shape, and [SubtitleTrackRules.choose] already prefers such a
     * track to no subtitles. Returning null for it made this pass DISABLE the
     * very track the activity's own selection had just armed - subtitles that
     * appeared for a moment and were then switched off.
     *
     * The audio side keeps its plain first-match: this engine draws every audio
     * track it can select, and [fallbackAudioTrack] owns what happens when
     * nothing matches.
     *
     * Matching goes through [LanguageMatch] because the stored preference is a
     * two-letter code and the file's tags are almost always three-letter ones.
     * Split out from [applyLanguage] so the rule can be pinned by a test that
     * builds fake groups instead of a player.
     */
    internal fun matchingOverride(
        tracks: Tracks,
        type: Int,
        language: String,
        /**
         * Flat text-track positions this device has already SEEN draw bitmaps
         * for this title (see SubtitleBitmapProofs), so this pass ranks them
         * behind a same-kind text track exactly like [SubtitleTrackRules.choose]
         * does. Empty for audio, and for a title with no record.
         */
        provenBitmapPositions: Set<Int> = emptySet()
    ): TrackSelectionOverride? {
        if (type == C.TRACK_TYPE_TEXT) {
            // Text is KIND-ranked within the language, not first-wins: this pass
            // runs on every READY and rebuffer, so a first-wins order re-armed
            // the forced track moments after the initial selection had picked
            // SDH (which is [SubtitleTrackRules.choose]'s preferred-language
            // bucket, the same ranking). Collect the drawable tracks, then take
            // the best kind in the first block that has one.
            //
            // Two blocks, in the order [SubtitleTrackRules.choose] ranks them:
            // the tracks tagged with the language asked for, then the ones that
            // state no language this app can match. The second block is what
            // makes this pass agree with the initial selection: on a file whose
            // subtitle tracks are all untagged (the common rip shape) the
            // activity arms one of them, and a pass that only knew about
            // tagged matches answered "no track for 'en'" and DISABLED text - on
            // the same READY.
            val taggedLocations =
                mutableListOf<Pair<androidx.media3.common.TrackGroup, Int>>()
            val taggedCandidates = mutableListOf<SubtitleTrackRules.Candidate>()
            val untaggedLocations =
                mutableListOf<Pair<androidx.media3.common.TrackGroup, Int>>()
            val untaggedCandidates = mutableListOf<SubtitleTrackRules.Candidate>()
            // The flat index the picker and the proven-bitmap memory use: it
            // counts EVERY text track, including the ones skipped below, because
            // a stored record is addressed by that same number.
            var flatPosition = 0
            tracks.groups
                .filter { it.type == type }
                .forEach { group ->
                    for (i in 0 until group.length) {
                        val position = flatPosition++
                        val format = group.getTrackFormat(i)
                        val tagged = LanguageMatch.matches(language, format.language)
                        // "States no language this app can match" - blank, or
                        // one of the undetermined codes - is untagged, which is
                        // also how [SubtitleTrackRules] reads a tag. Anything
                        // else is a language the viewer did not ask for and is
                        // left out, exactly as before.
                        val untagged =
                            !tagged && LanguageMatch.canonical(format.language) == null
                        if (!tagged && !untagged) continue
                        val supported = group.isTrackSupported(i)
                        // A bitmap or unsupported track draws nothing; the
                        // caller's "no track" path (NeedsMpv handoff / fetch)
                        // owns it, exactly as the old skip did.
                        if (
                            SubtitleTrackRules.cannotDrawNote(
                                mimeType = format.sampleMimeType,
                                supported = supported
                            ) != null
                        ) continue
                        val candidate = SubtitleTrackRules.Candidate(
                            language = format.language,
                            mimeType = format.sampleMimeType,
                            forced = format.selectionFlags and C.SELECTION_FLAG_FORCED != 0,
                            supported = supported,
                            title = format.label,
                            position = position
                        )
                        if (tagged) {
                            taggedLocations += group.mediaTrackGroup to i
                            taggedCandidates += candidate
                        } else {
                            untaggedLocations += group.mediaTrackGroup to i
                            untaggedCandidates += candidate
                        }
                    }
                }
            val taggedBest = SubtitleTrackRules.bestLanguageMatchIndex(
                taggedCandidates,
                provenBitmapPositions,
                hearingPreference
            )
            if (taggedBest != null) {
                val (group, index) = taggedLocations[taggedBest]
                return TrackSelectionOverride(group, index)
            }
            val untaggedBest = SubtitleTrackRules.bestLanguageMatchIndex(
                untaggedCandidates,
                provenBitmapPositions,
                hearingPreference
            ) ?: return null
            val (group, index) = untaggedLocations[untaggedBest]
            return TrackSelectionOverride(group, index)
        }
        var matched: TrackSelectionOverride? = null
        tracks.groups
            .filter { it.type == type }
            .forEach { group ->
                if (matched != null) return@forEach
                for (i in 0 until group.length) {
                    val format = group.getTrackFormat(i)
                    // G4: commentary/descriptive audio never auto-arms.
                    if (type == C.TRACK_TYPE_AUDIO &&
                        !SystemCaptionRules.isMainAudioLabel(audioTrackLabel(format))
                    ) continue
                    if (!LanguageMatch.matches(language, format.language)) continue
                    matched = TrackSelectionOverride(group.mediaTrackGroup, i)
                    return@forEach
                }
            }
        return matched
    }

    /**
     * Applies a language to the running player: pick the first track whose
     * language matches, or (for subtitles) leave text disabled when nothing
     * matches — a subtitle language the stream does not carry must not
     * silently show the wrong track.
     *
     * "Nothing matches" is about tracks that state a language this app can
     * read ([LanguageMatch]): a track that states none at all is the viewer's
     * own language often enough that [SubtitleTrackRules.choose] already prefers
     * it to no subtitles, and this pass follows that rule rather than turning
     * off the track the same session had just armed (see [matchingOverride]).
     *
     * Matching goes through [LanguageMatch] because the stored preference is a
     * two-letter code and the file's tags are almost always three-letter ones.
     */
    fun applyLanguage(
        player: Player?,
        type: Int,
        language: String,
        provenBitmapPositions: Set<Int> = emptySet()
    ): Boolean {
        if (player == null) return false

        // Nothing asked for on the audio side ("Auto" with no global default):
        // leave the file's own choice alone rather than logging a miss.
        if (type == C.TRACK_TYPE_AUDIO && language.isBlank()) return false

        if (type == C.TRACK_TYPE_TEXT && language.isBlank()) {
            player.trackSelectionParameters = player.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
            return true
        }

        val override = matchingOverride(player.currentTracks, type, language, provenBitmapPositions)
        if (override == null) {
            if (type == C.TRACK_TYPE_TEXT) {
                player.trackSelectionParameters = player.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
                Log.i(TAG, "no subtitle track for '$language'; subtitles off")
                return false
            }
            // Audio, and nothing in that language. "Keeping current" is the
            // muxer's default track, and on a dual-audio EN/RU release that is
            // the Russian one - the preference looks ignored. Take the first
            // track NOT known to be the wrong language instead: an untagged
            // track might be the one asked for, while a `rus` track certainly
            // is not. When every track names a language, the current one stands
            // exactly as before.
            logTracks(player, type)
            val fallback = fallbackAudioTrack(player, language)
            if (fallback != null) {
                player.trackSelectionParameters = player.trackSelectionParameters
                    .buildUpon()
                    .setOverrideForType(
                        TrackSelectionOverride(fallback.group.mediaTrackGroup, fallback.index)
                    )
                    .build()
                Log.i(
                    TAG,
                    "no '$language' audio track; avoided the current default and picked " +
                        "track ${fallback.index} (" +
                        (fallback.group.getTrackFormat(fallback.index).language ?: "untagged") +
                        ")"
                )
                if (type == C.TRACK_TYPE_AUDIO) {
                    val refs = trackRefs(player, C.TRACK_TYPE_AUDIO)
                    val seat = refs.indexOf(fallback).coerceAtLeast(0)
                    val chosen = LanguageMatch.canonical(fallback.group.getTrackFormat(fallback.index).language)
                        ?: "untagged"
                    PlaybackSessionTrace.note(
                        AudioLanguageGuard.tracksTrace(
                            tracks = audioTracksTrace(player),
                            chosen = chosen,
                            seat = seat,
                            reason = "avoid-known-wrong",
                            stored = audioTrackSignature
                        )
                    )
                }
                return true
            }
            Log.i(
                TAG,
                "no audio track for '$language'; every track names a language, keeping current"
            )
            return false
        }

        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .apply {
                if (type == C.TRACK_TYPE_TEXT) setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            }
            .setOverrideForType(override)
            .build()
        Log.i(TAG, "applied language '$language' to track type $type")
        if (type == C.TRACK_TYPE_AUDIO) {
            val refs = trackRefs(player, C.TRACK_TYPE_AUDIO)
            val seat = refs.indexOfFirst { ref ->
                LanguageMatch.matches(language, ref.group.getTrackFormat(ref.index).language)
            }.coerceAtLeast(0)
            val chosen = LanguageMatch.canonical(language) ?: language
            PlaybackSessionTrace.note(
                AudioLanguageGuard.tracksTrace(
                    tracks = audioTracksTrace(player),
                    chosen = chosen,
                    seat = seat,
                    reason = "language-tier",
                    stored = audioTrackSignature
                )
            )
        }
        return true
    }

    private fun audioTracksTrace(player: Player): String =
        trackRefs(player, C.TRACK_TYPE_AUDIO).joinToString(",") { ref ->
            val format = ref.group.getTrackFormat(ref.index)
            val lang = LanguageMatch.canonical(format.language) ?: "untagged"
            val codec = signatureCodecOf(
                format.codecs?.takeIf { it.isNotBlank() } ?: format.sampleMimeType
            )
            val channels = format.channelCount.coerceAtLeast(0)
            "$lang|$codec|$channels"
        }
}

/**
 * One audio track as the player's pickers list it: language, codec, channel
 * count and bitrate, e.g. "ENG • EAC3 • 6ch • 640 kbps".
 *
 * The codec is the field a viewer picks *between* — the same film often ships
 * twice in one file (5.1 and stereo, or a dub and a commentary) — so it must
 * not go missing. Language alone was all this used to show, because it read
 * [Format.codecs] and nothing fills that in for container audio: media3's
 * Matroska and FFmpeg paths leave it empty for essentially every audio track.
 * The format's sample MIME type carries the same information ("audio/eac3"),
 * so it is the fallback and the codec field is always populated.
 */
internal fun audioTrackLabel(format: Format): String {
    val parts = mutableListOf<String>()
    format.language?.takeIf { LanguageMatch.canonical(it) != null }
        ?.uppercase()?.takeIf { it.isNotBlank() }?.let { parts.add(it) }

    // E6: two tracks in the same language and layout (an ordinary 5.1 mix and
    // a commentary or audio-description 5.1 mix) must look different. Media3
    // carries the role in roleFlags and any authored name in label.
    val roles = mutableListOf<String>()
    val flags = format.roleFlags
    if (flags and C.ROLE_FLAG_COMMENTARY != 0) roles.add("COMMENTARY")
    if (flags and C.ROLE_FLAG_DESCRIBES_VIDEO != 0) roles.add("DESCRIPTIVE")
    if (flags and C.ROLE_FLAG_CAPTION != 0) roles.add("SDH")
    format.label?.trim()?.takeIf { it.isNotBlank() }?.let { label ->
        if (roles.none { it.equals(label, ignoreCase = true) }) roles.add(label)
    }
    parts.addAll(roles)

    val codec = normalizeCodec(format.codecs?.takeIf { it.isNotBlank() } ?: format.sampleMimeType)
    if (codec != "—") parts.add(codec.uppercase())

    if (format.channelCount > 0) parts.add("${format.channelCount}ch")
    if (format.bitrate > 0) parts.add("${format.bitrate / 1_000} kbps")
    return if (parts.isEmpty()) "Track" else parts.joinToString(" • ")
}
