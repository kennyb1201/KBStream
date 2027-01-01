package com.kennyb1201.kbstream.ui.player

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.settings.AppPreferences

/**
 * The MPV player's settings panel.
 *
 * It carries the same sections in the same order as the main player's panel -
 * STREAM, VIDEO, SUBTITLES, LANGUAGE, A/V SYNC, subtitle position, reset - with
 * the same pill rows, because [PillPanelUi] is literally the same code the main
 * panel uses. What differs is only what has to: every control here sets an mpv
 * property instead of an ExoPlayer one, and the two rows ExoPlayer has and mpv
 * cannot offer (buffer mode, tunneling) are absent rather than dead.
 *
 * Values are stored exactly where the main player stores them, so the engine
 * choice does not change what a title remembers: languages, A/V offsets and the
 * specific audio track go to [PlayerTitlePrefs] under the same title key, and
 * the subtitle look goes to the global display preferences.
 */
internal class MpvSettingsSection(
    private val activity: MpvPlayerActivity,
    private val panel: View
) {

    private val ui = PillPanelUi(activity)

    private var built = false
    private var streamLabel: TextView? = null
    private var memory: TextView? = null
    private var syncLabel: TextView? = null
    private var trackColumn: LinearLayout? = null

    /** Labels of the track rows currently built; null until built once. */
    private var trackLabels: List<String>? = null

    private val aspectPills = mutableListOf<Pair<TextView, Int>>()
    private val speedPills = mutableListOf<Pair<TextView, Float>>()
    private var speedLiveNote: TextView? = null
    private val decodePills = mutableListOf<Pair<TextView, Boolean>>()
    private val sizePills = mutableListOf<Pair<TextView, Int>>()
    private val backgroundPills = mutableListOf<Pair<TextView, Int>>()
    private val audioPills = mutableListOf<Pair<TextView, String>>()
    private val subtitlePills = mutableListOf<Pair<TextView, String>>()
    private val trackPills = mutableListOf<Pair<TextView, String>>()
    private val audioDelayPills = mutableListOf<Pair<TextView, Int>>()
    private val subtitleOffsetPills = mutableListOf<Pair<TextView, Int>>()
    private val positionPills = mutableListOf<Pair<TextView, Int>>()
    private val audioOutputPills = mutableListOf<Pair<TextView, Int>>()
    private val downmixPills = mutableListOf<Pair<TextView, Int>>()
    private val volumePills = mutableListOf<Pair<TextView, Int>>()
    private val nightModePills = mutableListOf<Pair<TextView, Boolean>>()
    private val nightStrengthPills = mutableListOf<Pair<TextView, String>>()
    private val dialoguePads = mutableListOf<TextView>()
    private var dialogueValue: TextView? = null
    private val bufferPills = mutableListOf<Pair<TextView, Int>>()
    private var bufferNote: TextView? = null
    private var externalSubtitleLabel: TextView? = null
    private var skipLabel: TextView? = null
    private var skipNote: TextView? = null
    private val skipPills = mutableListOf<Pair<TextView, Boolean>>()
    private var audioDelayZeroPill: TextView? = null
    private var subtitleOffsetZeroPill: TextView? = null

    /** The same "Auto · English" pills the main player's panel shows. */
    private val audioLanguageEntries = PlayerTrackBridge.localizedLanguageOptions(
        activity,
        AppPreferences.getPreferredAudioLanguage(activity)
    )
    private val subtitleLanguageEntries = PlayerTrackBridge.localizedLanguageOptions(
        activity,
        AppPreferences.getPreferredSubtitleLanguage(activity)
    )

    /** Guards against re-entering [refresh] from a layout pass it caused. */
    private var refreshing = false

    /** Builds the section once, into the panel's own column. */
    fun attach() {
        val column = (panel as? ViewGroup)?.getChildAt(0) as? LinearLayout ?: return
        if (built) return
        built = true

        // ── STREAM ─────────────────────────────────────────────────────
        // What mpv ended up playing and decoding, where the main player lists
        // its resolution / bitrate / codec lines.
        column.addView(ui.header(activity.getString(R.string.player_section_stream), topMarginDp = 16))
        streamLabel = ui.label("", topMarginDp = 2).also { column.addView(it) }

        // ── VIDEO ──────────────────────────────────────────────────────
        // 16, the beat every other section header in both player panels uses:
        // at 14 the VIDEO header sat 2dp closer to the pill grid above it than
        // STREAM's own header did to the panel top.
        column.addView(ui.header(activity.getString(R.string.player_info_video), topMarginDp = 16))
        column.addView(ui.label(activity.getString(R.string.player_aspect_ratio), topMarginDp = 6))
        ui.addPillGrid(
            column,
            4,
            ASPECT_MODES.indices.map { index -> aspectModeLabel(activity, index) to index },
            aspectPills
        ) { index ->
            activity.chooseAspect(index)
            refresh()
        }

        // The main player's own speed list, labels included, so the button and
        // the panel agree in both engines.
        column.addView(ui.label(activity.getString(R.string.player_info_label_speed), topMarginDp = 8))
        ui.addPillGrid(
            column,
            4,
            SPEED_OPTIONS.map { speed ->
                PlaybackSpeedRules.optionLabel(activity, speed, activity.isLiveSession()) to speed
            },
            speedPills
        ) { speed ->
            activity.chooseSpeed(speed)
            refresh()
        }
        if (activity.isLiveSession()) {
            speedLiveNote = ui.label(PlaybackSpeedRules.liveNote(activity), topMarginDp = 4)
                .also { column.addView(it) }
        }

        // Engine-specific, so it lives here rather than in the control bar: the
        // main player has no equivalent because ExoPlayer cannot decode in
        // software at all.
        // On the MediaCodec embed output the Software pill is not an escape
        // hatch - it reproduces the headline symptom. That output renders
        // IMGFMT_MEDIACODEC frames straight to the Surface and accepts them only
        // from the zero-copy --hwdec=mediacodec path, so `hwdec=no` leaves
        // nothing to show: black screen, audio playing. The note below actively
        // sold it as "the way out when this box has no video decoders left" on
        // exactly the boxes the old device table sent here (see
        // MpvVideoOutput.resolve - `auto` opens the GPU path everywhere since
        // the 2026-10-28 confirmation, so this output is now a manual choice).
        // The pill is therefore only offered when this session's output can draw
        // a copied frame, and the note says why when it cannot.
        val softwareUnavailable = activity.videoOutputIsMediaCodecEmbed()
        column.addView(ui.label(activity.getString(R.string.player_decoding), topMarginDp = 8))
        ui.addPillRow(
            column,
            4,
            if (softwareUnavailable) {
                listOf(activity.getString(R.string.player_hardware) to true)
            } else {
                listOf(
                    activity.getString(R.string.player_hardware) to true,
                    activity.getString(R.string.player_software) to false
                )
            },
            decodePills
        ) { hardware ->
            activity.chooseHardwareDecoding(hardware)
            refresh()
        }
        column.addView(
            ui.label(
                activity.getString(
                    if (softwareUnavailable) R.string.player_decoding_hw_only
                    else R.string.player_decoding_sw_reason
                ),
                topMarginDp = 4
            )
        )

        // The main player's Network buffer row. mpv's cache is a per-file
        // option, so a change made here is taken by the next title rather than
        // by the one playing - which is what the note under the row says.
        //
        // The SAME three choices the main panel offers, Auto included. The
        // value is one global preference (AppPreferences.getDefaultBufferMode,
        // which the Settings screen and the main player write), and it can be 2
        // (Auto) - so a two-pill row left the row with NO pill selected and the
        // note reading "Best for most streams" while the stored setting said
        // something else. Auto is genuinely meaningful here: mpv has no live
        // path, so it settles on Balanced (see MpvPlayerView.applyCacheOptions),
        // which is what the note now says instead of hiding the state.
        column.addView(ui.label(activity.getString(R.string.settings_network_buffer_2), topMarginDp = 10))
        ui.addPillRow(
            column,
            4,
            listOf(
                activity.getString(R.string.player_buffer_auto) to 2,
                activity.getString(R.string.player_buffer_balanced) to 0,
                activity.getString(R.string.player_buffer_low) to 1
            ),
            bufferPills
        ) { mode ->
            activity.chooseBufferMode(mode)
            refresh()
        }
        bufferNote = ui.label(bufferNoteText(), topMarginDp = 4).also { column.addView(it) }

        // ── SUBTITLES ──────────────────────────────────────────────────
        column.addView(ui.header(activity.getString(R.string.player_info_subtitles), topMarginDp = 16))
        // Same output, same honesty: the MediaCodec embed path cannot draw
        // subtitles at all (mpv's own docs for it: "subtitle rendering, OSD/OSC,
        // video filters, etc are not available with this driver"), so every
        // control below sets something that cannot take effect. The main
        // player's picker annotates tracks it cannot draw; this is the panel's
        // equivalent.
        if (activity.videoOutputIsMediaCodecEmbed()) {
            column.addView(
                ui.label(
                    activity.getString(R.string.player_subtitle_no_draw),
                    topMarginDp = 4
                )
            )
        }
        column.addView(ui.label(activity.getString(R.string.player_sub_size), topMarginDp = 6))
        ui.addPillRow(
            column,
            4,
            listOf(
                activity.getString(R.string.player_sub_small) to 0,
                activity.getString(R.string.player_sub_normal) to 1,
                activity.getString(R.string.player_sub_large) to 2,
                activity.getString(R.string.player_sub_xl) to 3
            ),
            sizePills
        ) { size ->
            activity.chooseSubtitleSize(size)
            refresh()
        }

        column.addView(ui.label(activity.getString(R.string.player_sub_background), topMarginDp = 8))
        ui.addPillRow(
            column,
            4,
            listOf(
                activity.getString(R.string.player_sub_bg_none) to 0,
                activity.getString(R.string.player_sub_bg_semi) to 1,
                activity.getString(R.string.player_sub_bg_solid) to 2,
                activity.getString(R.string.player_sub_bg_text) to 3
            ),
            backgroundPills
        ) { background ->
            activity.chooseSubtitleBackground(background)
            refresh()
        }
        column.addView(
            ui.label(
                activity.getString(R.string.player_sub_styled_note),
                topMarginDp = 4
            )
        )
        // The sidecar a viewer loaded from a file or from OpenSubtitles, the
        // same line the main player's panel shows.
        externalSubtitleLabel = ui.label("", topMarginDp = 6).also { column.addView(it) }

        // ── LANGUAGE ───────────────────────────────────────────────────
        column.addView(ui.header(activity.getString(R.string.player_section_language), topMarginDp = 16))
        memory = ui.label("", topMarginDp = 0).also { column.addView(it) }

        column.addView(ui.label(activity.getString(R.string.player_audio_label), topMarginDp = 8))
        ui.addPillGrid(column, 4, audioLanguageEntries, audioPills) { code ->
            activity.chooseAudioLanguage(code)
            refresh()
        }

        // The file's real tracks, listed once mpv has parsed it.
        column.addView(ui.label(activity.getString(R.string.player_specific_track), topMarginDp = 10))
        trackColumn = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }.also { column.addView(it) }

        // A trailer plays no subtitles (B6), matching ExoPlayer's panel: the
        // subtitle language pills leave the panel and no press can arm one.
        if (!activity.isTrailerSession) {
            column.addView(ui.label(activity.getString(R.string.player_subtitles), topMarginDp = 10))
            ui.addPillGrid(column, 4, subtitleLanguageEntries, subtitlePills) { code ->
                activity.chooseSubtitleLanguage(code)
                refresh()
            }
        }

        // ── AUDIO ──────────────────────────────────────────────────────
        // The main player's own three knobs, over mpv's properties and audio
        // filter instead of the app's PCM chain. "Global" follows Settings →
        // Video & Audio; anything else is remembered for THIS title only, so a
        // badly mixed series does not push the next one through the same boost.
        column.addView(ui.header(activity.getString(R.string.player_audio_label), topMarginDp = 16))
        column.addView(
            ui.label(
                activity.getString(
                    if (activity.hasTitleMemory()) R.string.player_tuning_show
                    else R.string.player_tuning_session
                ),
                topMarginDp = 0
            )
        )

        column.addView(ui.label(activity.getString(R.string.settings_audio_output), topMarginDp = 8))
        ui.addPillGrid(
            column,
            4,
            PlayerAudioTuning.audioOutputOptions(activity),
            audioOutputPills
        ) { mode ->
            activity.chooseAudioOutput(mode)
            refresh()
        }

        column.addView(ui.label(activity.getString(R.string.settings_downmix), topMarginDp = 8))
        ui.addPillGrid(
            column,
            4,
            listOf(activity.getString(R.string.player_global) to -1) +
                PlayerAudioTuning.downmixOptions(activity),
            downmixPills
        ) { target ->
            activity.chooseAudioDownmix(target)
            refresh()
        }
        column.addView(
            ui.label(
                activity.getString(R.string.player_audio_downmix_desc_mpv),
                topMarginDp = 4
            )
        )

        // A level, not a set of choices: the same ± stepper the main player's
        // panel carries, so the dialogue boost reads and drives the same way in
        // both engines. The bottom step is "Global" (follow Settings).
        column.addView(ui.label(activity.getString(R.string.settings_dialogue_boost), topMarginDp = 8))
        dialogueValue = ui.addStepperRow(
            column,
            4,
            onMinus = { stepDialogue(-1) },
            onPlus = { stepDialogue(1) },
            pads = dialoguePads
        )
        column.addView(
            ui.label(
                activity.getString(R.string.player_dialogue_desc_mpv),
                topMarginDp = 4
            )
        )

        // A toggle, not a level: on this engine it is one FFmpeg filter
        // (`dynaudnorm`, see MpvAudioChains.NIGHT_MODE_FILTER) rather than a
        // number to step. Global - v1 has no per-title override.
        column.addView(ui.label(activity.getString(R.string.settings_night_mode), topMarginDp = 8))
        ui.addPillGrid(
            column,
            4,
            listOf(
                activity.getString(R.string.player_toggle_off) to false,
                activity.getString(R.string.player_toggle_on) to true
            ),
            nightModePills
        ) { enabled ->
            activity.chooseNightMode(enabled)
            refresh()
        }
        column.addView(
            ui.label(
                activity.getString(R.string.player_night_desc),
                topMarginDp = 4
            )
        )
        // C5: Gentle / Standard / Strong; Standard is the original curve.
        column.addView(ui.label(activity.getString(R.string.settings_night_strength), topMarginDp = 8))
        ui.addPillGrid(
            column,
            4,
            NightStrength.entries.map { activity.getString(it.labelRes) to it.stored },
            nightStrengthPills
        ) { strength ->
            activity.chooseNightStrength(strength)
            refresh()
        }

        column.addView(ui.label(activity.getString(R.string.settings_volume_boost_2), topMarginDp = 8))
        ui.addPillGrid(
            column,
            4,
            listOf(activity.getString(R.string.player_global) to -1) +
                PlayerAudioTuning.volumeOptions(activity),
            volumePills
        ) { db ->
            activity.chooseAudioVolumeBoost(db)
            refresh()
        }
        column.addView(
            ui.label(
                activity.getString(R.string.player_volume_desc_mpv),
                topMarginDp = 4
            )
        )

        // ── A / V SYNC ─────────────────────────────────────────────────
        column.addView(ui.header(activity.getString(R.string.player_section_av_sync), topMarginDp = 16))
        syncLabel = ui.label("", topMarginDp = 0).also { column.addView(it) }

        column.addView(ui.label(activity.getString(R.string.player_audio_delay), topMarginDp = 6))
        // Nudge pills rather than a slider: one remote press per step, and it
        // matches the pill rows the panel already uses.
        val audioSteps = listOf(
            activity.getString(R.string.player_offset_minus_5s) to -5_000,
            activity.getString(R.string.player_offset_minus_500ms) to -500,
            activity.getString(R.string.player_offset_zero_plain) to 0,
            activity.getString(R.string.player_offset_plus_500ms) to 500,
            activity.getString(R.string.player_offset_plus_5s) to 5_000
        )
        ui.addPillRow(column, 4, audioSteps, audioDelayPills) { step ->
            val current = activity.audioDelayMs()
            activity.chooseAudioDelay(if (step == 0) 0 else current + step)
            refresh()
        }
        audioDelayZeroPill = audioDelayPills.firstOrNull { it.second == 0 }?.first

        column.addView(ui.label(activity.getString(R.string.player_subtitle_offset), topMarginDp = 8))
        val subtitleSteps = listOf(
            activity.getString(R.string.player_offset_minus_10s) to -10_000,
            activity.getString(R.string.player_offset_minus_1s) to -1_000,
            activity.getString(R.string.player_offset_minus_100ms) to -100,
            activity.getString(R.string.player_offset_zero) to 0,
            activity.getString(R.string.player_offset_plus_100ms) to 100,
            activity.getString(R.string.player_offset_plus_1s) to 1_000,
            activity.getString(R.string.player_offset_plus_10s) to 10_000
        )
        ui.addPillRow(column, 4, subtitleSteps, subtitleOffsetPills) { step ->
            val current = activity.subtitleOffsetMs()
            activity.chooseSubtitleOffset(if (step == 0) 0 else current + step)
            refresh()
        }
        subtitleOffsetZeroPill = subtitleOffsetPills.firstOrNull { it.second == 0 }?.first

        column.addView(ui.label(activity.getString(R.string.player_subtitle_position), topMarginDp = 10))
        ui.addPillRow(
            column,
            4,
            listOf(
                activity.getString(R.string.player_position_low) to 0,
                activity.getString(R.string.player_position_mid) to 1,
                activity.getString(R.string.player_position_high) to 2
            ),
            positionPills
        ) { position ->
            activity.chooseSubtitlePosition(position)
            refresh()
        }

        if (activity.hasTitleMemory()) {
            column.addView(ui.label("", topMarginDp = 0))
            ui.addPillRow(column, 4, listOf(activity.getString(R.string.player_reset_show) to 1), null) {
                activity.forgetThisTitle()
                refresh()
            }
        }

        // ── SKIPPING (F5) ─────────────────────────────────────────────
        column.addView(ui.header(activity.getString(R.string.player_section_skipping), topMarginDp = 16))
        skipLabel = ui.label("", topMarginDp = 2).also { column.addView(it) }
        ui.addPillGrid(
            column,
            4,
            listOf(
                activity.getString(R.string.player_toggle_off) to false,
                activity.getString(R.string.player_toggle_on) to true
            ),
            skipPills
        ) { enabled ->
            val type = activity.panelSkipType() ?: return@addPillGrid
            activity.setAutoSkipForKind(type, enabled) { refresh() }
        }
        skipNote = ui.label("", topMarginDp = 4).also { column.addView(it) }
    }

    /**
     * One press of the dialogue stepper's pads; see
     * [PlayerAudioTuning.stepDialogueLevel] for what a step away from "Global"
     * starts from.
     *
     * The step itself is taken by the activity, not here: this panel is the only
     * stepper left for the control now that the bar's pair is gone, and both
     * players keep that step in one place (see
     * MpvPlayerActivity.stepDialogueBoost).
     */
    private fun stepDialogue(delta: Int) {
        activity.stepDialogueBoost(delta)
        refresh()
    }

    private fun bufferNoteText(): String {
        val note = activity.getString(
            when (activity.bufferMode()) {
                1 -> R.string.player_buffer_note_live
                2 -> R.string.player_buffer_note_auto_mpv
                else -> R.string.player_buffer_note_best
            }
        )
        return "$note · ${activity.getString(R.string.player_buffer_deferral_note)}"
    }

    /** Re-renders every pill and label from the player's current state. */
    fun refresh() {
        if (refreshing) return
        refreshing = true
        try {
            streamLabel?.text = activity.diagnosticsText()
            memory?.text = activity.languageMemoryNote()

            aspectPills.forEach { (view, index) -> ui.stylePill(view, activity.aspectModeIndex() == index) }
            speedPills.forEach { (view, speed) ->
                ui.stylePill(view, activity.playbackSpeed() == speed)
                view.contentDescription = view.text
            }
            speedLiveNote?.visibility = if (activity.isLiveSession()) View.VISIBLE else View.GONE
            decodePills.forEach { (view, hardware) ->
                ui.stylePill(view, activity.hardwareDecoding() == hardware)
            }
            sizePills.forEach { (view, size) -> ui.stylePill(view, activity.subtitleSize() == size) }
            backgroundPills.forEach { (view, background) ->
                ui.stylePill(view, activity.subtitleBackground() == background)
            }
            // Pills paint the playing track's state, not the stored signature
            // or language preference.
            val playingAudio = activity.audioTrackOptions().firstOrNull { it.selected }
            val playingAudioLanguage = if (playingAudio != null) {
                playingAudio.language
            } else {
                activity.audioLanguage()
            }
            audioPills.forEach { (view, code) ->
                ui.stylePill(
                    view,
                    PlayerTrackBridge.languagePillSelected(playingAudioLanguage, code)
                )
            }
            val subtitlesOff = activity.subtitlesOffSelected()
            val externalSubtitleActive = activity.externalSubtitleActiveNow()
            val subtitleLanguageLocked = PlayerTrackBridge.isKidsProfile()
            subtitlePills.forEach { (view, code) ->
                view.isEnabled = !subtitleLanguageLocked
                view.isFocusable = !subtitleLanguageLocked
                view.alpha = if (subtitleLanguageLocked) 0.35f else 1f
                ui.stylePill(
                    view,
                    !subtitlesOff && !externalSubtitleActive &&
                        PlayerTrackBridge.languagePillSelected(
                            activity.subtitleLanguage(),
                            code
                        )
                )
            }
            audioDelayZeroPill?.let { ui.stylePill(it, activity.audioDelayMs() == 0) }
            subtitleOffsetZeroPill?.let { ui.stylePill(it, activity.subtitleOffsetMs() == 0) }
            positionPills.forEach { (view, index) ->
                ui.stylePill(view, activity.subtitlePosition() == index)
            }
            nightModePills.forEach { (view, on) ->
                ui.stylePill(view, AppPreferences.getAudioNightMode(activity) == on)
            }
            nightStrengthPills.forEach { (view, stored) ->
                ui.stylePill(view, AppPreferences.getAudioNightStrength(activity) == stored)
            }

            syncLabel?.text = activity.getString(
                R.string.player_audio_delay_subtitle_offset,
                activity.audioDelayMs().toString(),
                activity.subtitleOffsetMs().toString()
            )

            // The tuning pills mark the OVERRIDE, not the resolved value: -1 is
            // the "Global" pill, which is why the row reads the same here as it
            // does in the main player's panel.
            audioOutputPills.forEach { (view, mode) ->
                ui.stylePill(view, activity.audioOutput() == mode)
                view.contentDescription = view.text
            }
            downmixPills.forEach { (view, value) ->
                ui.stylePill(view, activity.audioDownmixOverride() == value)
            }
            dialogueValue?.text = PlayerAudioTuning.dialogueLevelText(
                activity,
                activity.dialogueBoostOverride()
            )
            volumePills.forEach { (view, value) ->
                ui.stylePill(view, activity.volumeBoostOverride() == value)
            }
            // Batch B2: explicit Passthrough with Night off paints the ordinary
            // tuning knobs bypassed; pressing one explains instead of pretending.
            val bypassedAlpha = if (activity.audioTuningBypassed()) 0.35f else 1f
            (downmixPills.map { it.first } +
                volumePills.map { it.first } +
                dialoguePads +
                listOfNotNull(dialogueValue)).forEach { view ->
                view.alpha = bypassedAlpha
            }
            bufferPills.forEach { (view, mode) ->
                ui.stylePill(view, activity.bufferMode() == mode)
            }
            bufferNote?.text = bufferNoteText()
            externalSubtitleLabel?.text = when {
                externalSubtitleActive -> activity.getString(
                    R.string.player_sub_loaded,
                    activity.externalSubtitleNote()
                        ?: activity.getString(R.string.player_subtitles)
                )
                subtitlesOff -> activity.getString(R.string.player_off)
                else -> activity.getString(R.string.player_sub_none_loaded)
            }

            rebuildTrackRows()
            refreshSkipPanel()
        } finally {
            refreshing = false
        }
    }

    /** F5: paints the current kind's auto-skip state honestly. */
    private fun refreshSkipPanel() {
        val label = skipLabel ?: return
        val type = activity.panelSkipType()
        val source = activity.panelSkipSource()
        if (type == null) {
            label.text = activity.getString(R.string.player_skipping_no_active_segment)
            skipPills.forEach { (view, _) -> view.visibility = View.GONE }
            skipNote?.text = ""
            skipNote?.visibility = View.GONE
            return
        }
        label.text = activity.getString(
            R.string.player_skipping_current_kind,
            type.segmentNoun(activity)
        )
        val canToggle = source?.buttonOnly != true &&
            (type == IntroDbMarkerType.Intro || type == IntroDbMarkerType.Recap ||
                type == IntroDbMarkerType.Credits || type == IntroDbMarkerType.Outro)
        skipPills.forEach { (view, enabled) ->
            view.visibility = if (canToggle) View.VISIBLE else View.GONE
            view.isEnabled = canToggle
            view.isFocusable = canToggle
            view.alpha = if (canToggle) 1f else 0.35f
            ui.stylePill(view, canToggle && activity.autoSkipForKind(type) == enabled)
            view.contentDescription = view.text
        }
        val note = when {
            source?.buttonOnly == true ->
                activity.getString(R.string.player_skipping_button_only_note)
            !canToggle -> activity.getString(R.string.player_skipping_never_auto)
            else -> ""
        }
        skipNote?.text = note
        skipNote?.visibility = if (note.isBlank()) View.GONE else View.VISIBLE
    }

    /**
     * Rebuilds the dynamic "specific track" rows only when the file's track list
     * actually changed - rebuilding on every layout pass would drop the focus
     * the user is navigating with.
     */
    private fun rebuildTrackRows() {
        val column = trackColumn ?: return
        val tracks = activity.audioTrackOptions()
        val labels = tracks.map { it.label }

        if (labels == trackLabels) {
            styleTrackRows(tracks)
            return
        }
        trackLabels = labels
        column.removeAllViews()
        trackPills.clear()

        if (tracks.isEmpty()) {
            column.addView(ui.label(activity.getString(R.string.player_listed_once), topMarginDp = 0))
            return
        }

        // "Default" = back to "any track in my language".
        ui.addPillRow(column, 4, listOf(activity.getString(R.string.player_default) to ""), trackPills) { signature ->
            activity.chooseAudioTrack(signature)
            refresh()
        }
        tracks.forEach { track ->
            ui.addPillRow(column, 4, listOf(track.label to track.signature), trackPills) { chosen ->
                activity.chooseAudioTrack(chosen)
                refresh()
            }
        }
        styleTrackRows(tracks)
    }

    /**
     * Selected means the track playing now, read from mpv's track list.
     * "Default" is never selected while a track plays.
     */
    private fun styleTrackRows(tracks: List<PlayerTrackBridge.AudioTrackOption>) {
        val playing = tracks.firstOrNull { it.selected }
        trackPills.forEach { (view, signature) ->
            val selected = if (playing != null) {
                playing.signature == signature
            } else {
                signature.isEmpty() && activity.audioTrackSignature().isBlank()
            }
            ui.stylePill(view, selected)
        }
    }
}
