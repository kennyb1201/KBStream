package com.kennyb1201.kbstream.ui.player

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.settings.AppPreferences

/**
 * Track and A/V controls for the player's settings panel.
 *
 * The player's panel is the legacy View tree from `activity_player.xml`, whose
 * rows sit past the tooling's edit window — so this section is built in code and
 * appended to the end of the panel's own column, reusing the panel's drawables,
 * type sizes and colors so it reads as part of it rather than as a bolt-on.
 *
 * Every choice is delegated to [PlayerTrackBridge]: it applies the choice to the
 * running player, remembers it per show, and reflects the state back. Nothing
 * here reimplements any of that, which is why a change made here behaves
 * identically to one made anywhere else.
 */
internal class PlayerPanelSection(
    private val activity: NativePlayerActivity,
    private val panel: View
) {

    private val context = activity

    /**
     * The pill / label / heading chrome, shared with the MPV player's panel so
     * the two cannot drift apart.
     */
    private val ui = PillPanelUi(activity)

    private var memory: TextView? = null
    private var syncLabel: TextView? = null
    private var trackColumn: LinearLayout? = null
    private var subtitleStateLabel: TextView? = null

    /** Labels of the track rows currently built; null until built once. */
    private var trackLabels: List<String>? = null

    private val audioPills = mutableListOf<Pair<TextView, String>>()
    private val subtitlePills = mutableListOf<Pair<TextView, String>>()
    private val audioLanguageEntries = PlayerTrackBridge.localizedLanguageOptions(
        context,
        AppPreferences.getPreferredAudioLanguage(context)
    )
    private val subtitleLanguageEntries = PlayerTrackBridge.localizedLanguageOptions(
        context,
        AppPreferences.getPreferredSubtitleLanguage(context)
    )
    private val trackPills = mutableListOf<Pair<TextView, String>>()
    private val audioDelayPills = mutableListOf<Pair<TextView, Int>>()
    private val positionPills = mutableListOf<Pair<TextView, Int>>()
    private val audioOutputPills = mutableListOf<Pair<TextView, Int>>()
    private val downmixPills = mutableListOf<Pair<TextView, Int>>()
    private val volumePills = mutableListOf<Pair<TextView, Int>>()
    private val nightModePills = mutableListOf<Pair<TextView, Boolean>>()
    private val nightStrengthPills = mutableListOf<Pair<TextView, String>>()
    private val dialoguePads = mutableListOf<TextView>()
    private val speedPills = mutableListOf<Pair<TextView, Float>>()
    private var audioDelayZeroPill: TextView? = null
    private var dialogueValue: TextView? = null
    private var speedLiveNote: TextView? = null
    private var skipLabel: TextView? = null
    private var skipNote: TextView? = null
    private val skipPills = mutableListOf<Pair<TextView, Boolean>>()

    /** Guards against re-entering [refresh] from a layout pass it caused. */
    private var refreshing = false

    /** Builds the section once, at the end of the panel's column. */
    fun attach() {
        val column = (panel as? ViewGroup)?.getChildAt(0) as? LinearLayout ?: return
        if (trackColumn != null) return

        // The end-of-episode panels (the Up Next card and the credits
        // recommendations) are in the same past-the-window XML tail, so their
        // finish is applied from code here - this is the first point after
        // bindViews() has inflated and bound both of them.
        activity.prepareEndOfEpisodePanels()

        // ── LANGUAGE ───────────────────────────────────────────────────
        column.addView(header(context.getString(R.string.player_section_language), topMarginDp = 16))
        memory = label("", topMarginDp = 0).also { column.addView(it) }

        column.addView(label(context.getString(R.string.player_audio_label), topMarginDp = 8))
        addPillGrid(column, 4, audioLanguageEntries, audioPills) { code ->
            PlayerTrackBridge.chooseAudioLanguage(context, code)
            refresh()
        }

        // The file's real tracks, listed once the player has parsed it.
        column.addView(label(context.getString(R.string.player_specific_track), topMarginDp = 10))
        trackColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }.also { column.addView(it) }

        // A trailer plays no subtitles at all (2026-12-07), so the row leaves
        // with the control-bar button: a language pill that cannot apply is
        // worse than no pill, because it appears to work and does nothing.
        if (!PlayerTrackBridge.isTrailerSession) {
            column.addView(label(context.getString(R.string.player_subtitles), topMarginDp = 10))
            addPillGrid(column, 4, subtitleLanguageEntries, subtitlePills) { code ->
                PlayerTrackBridge.chooseSubtitleLanguage(context, code)
                refresh()
            }
            subtitleStateLabel = label("", topMarginDp = 4).also { column.addView(it) }
            // Same style disclosure both engines paint (Batch I1/I6).
            column.addView(
                label(
                    context.getString(R.string.player_sub_styled_note),
                    topMarginDp = 2
                )
            )
            column.addView(
                label(
                    context.getString(R.string.settings_subtitle_offset_hint),
                    topMarginDp = 2
                )
            )
        }

        // ── SPEED (Batch F3) ────────────────────────────────────────────
        // Same pill grid and option list as the MPV panel. Live playback is
        // labeled with its live-edge consequence.
        column.addView(label(context.getString(R.string.player_info_label_speed), topMarginDp = 12))
        addPillGrid(
            column,
            4,
            PlaybackSpeedRules.OPTIONS.map { speed ->
                PlaybackSpeedRules.optionLabel(context, speed, activity.isLivePlayback()) to speed
            },
            speedPills
        ) { speed ->
            activity.chooseSpeedFromPanel(speed)
            refresh()
        }
        if (activity.isLivePlayback()) {
            speedLiveNote = label(PlaybackSpeedRules.liveNote(context), topMarginDp = 4)
                .also { column.addView(it) }
        }

        // ── A/V SYNC ───────────────────────────────────────────────────
        // ── AUDIO ───────────────────────────────────────────────────────
        // The app's own PCM knobs - the same three the MPV panel offers, over
        // the same prefs the global Settings screen writes. "Global" follows
        // Settings → Video & Audio; anything else is remembered for THIS show
        // only, so a badly mixed series does not push the next one through the
        // same boost.
        column.addView(header(context.getString(R.string.player_audio_label), topMarginDp = 16))
        column.addView(
            label(
                context.getString(
                    if (PlayerTrackBridge.titleKey == null) R.string.player_tuning_session
                    else R.string.player_tuning_show
                ),
                topMarginDp = 0
            )
        )

        column.addView(label(context.getString(R.string.settings_audio_output), topMarginDp = 8))
        addPillGrid(
            column,
            4,
            PlayerAudioTuning.audioOutputOptions(context),
            audioOutputPills
        ) { mode ->
            activity.chooseAudioOutput(mode)
            refresh()
        }

        column.addView(label(context.getString(R.string.settings_downmix), topMarginDp = 8))
        addPillGrid(
            column,
            4,
            listOf(context.getString(R.string.player_global) to -1) +
                PlayerAudioTuning.downmixOptions(context),
            downmixPills
        ) { target ->
            activity.chooseAudioDownmix(target)
            refresh()
        }
        column.addView(
            label(
                context.getString(R.string.player_audio_downmix_desc_panel),
                topMarginDp = 4
            )
        )

        // A level, not a set of choices: the pads step one at a time, so a
        // viewer can stop where it sounds right instead of picking between Off,
        // Low and High. The bottom step is "Global" (follow Settings).
        column.addView(label(context.getString(R.string.settings_dialogue_boost), topMarginDp = 8))
        dialogueValue = ui.addStepperRow(
            column,
            4,
            onMinus = { stepDialogue(-1) },
            onPlus = { stepDialogue(1) },
            pads = dialoguePads
        )
        column.addView(
            label(
                context.getString(R.string.player_dialogue_desc_panel),
                topMarginDp = 4
            )
        )

        // A toggle, not a level: Night Mode rides the gain against the signal
        // level (see AudioDownmix.NightModeCompressor), so there is nothing to
        // step. Global - v1 has no per-title override.
        column.addView(label(context.getString(R.string.settings_night_mode), topMarginDp = 8))
        addPillGrid(
            column,
            4,
            listOf(
                context.getString(R.string.player_toggle_off) to false,
                context.getString(R.string.player_toggle_on) to true
            ),
            nightModePills
        ) { enabled ->
            activity.setNightMode(enabled)
            refresh()
        }
        column.addView(
            label(
                context.getString(R.string.player_night_desc),
                topMarginDp = 4
            )
        )
        // C5: Gentle / Standard / Strong; Standard is the original curve.
        column.addView(label(context.getString(R.string.settings_night_strength), topMarginDp = 8))
        addPillGrid(
            column,
            4,
            NightStrength.entries.map { context.getString(it.labelRes) to it.stored },
            nightStrengthPills
        ) { strength ->
            activity.chooseNightStrength(strength)
            refresh()
        }

        column.addView(label(context.getString(R.string.settings_volume_boost_2), topMarginDp = 8))
        addPillGrid(
            column,
            4,
            listOf(context.getString(R.string.player_global) to -1) +
                PlayerAudioTuning.volumeOptions(context),
            volumePills
        ) { db ->
            activity.chooseAudioVolumeBoost(db)
            refresh()
        }
        column.addView(
            label(
                context.getString(R.string.player_volume_desc_panel),
                topMarginDp = 4
            )
        )

        column.addView(header(context.getString(R.string.player_section_av_sync), topMarginDp = 16))
        syncLabel = label("", topMarginDp = 0).also { column.addView(it) }

        column.addView(label(context.getString(R.string.player_audio_delay), topMarginDp = 6))
        // Nudge pills rather than a slider: one remote press per step, and it
        // matches the pill rows the panel already uses.
        val audioSteps = listOf(
            context.getString(R.string.player_offset_minus_5s) to -5_000,
            context.getString(R.string.player_offset_minus_500ms) to -500,
            context.getString(R.string.player_offset_zero_plain) to 0,
            context.getString(R.string.player_offset_plus_500ms) to 500,
            context.getString(R.string.player_offset_plus_5s) to 5_000
        )
        addPillRow(column, 4, audioSteps, audioDelayPills) { step ->
            if (activity.audioDelayAvailable()) {
                if (step == 0) {
                    PlayerTrackBridge.chooseAudioDelay(context, 0)
                } else {
                    PlayerTrackBridge.chooseAudioDelay(context, PlayerTrackBridge.audioDelayMs + step)
                }
            }
            refresh()
        }
        audioDelayZeroPill = audioDelayPills.firstOrNull { it.second == 0 }?.first

        // No subtitle-offset row here: the panel's own ± row above (SUBTITLES →
        // Offset) already owns that number, and two controls for one value read
        // as two settings. Those pads go through the bridge now, so an offset
        // dialled in there is remembered for the show exactly as these pills
        // were.

        column.addView(label(context.getString(R.string.player_subtitle_position), topMarginDp = 10))
        addPillRow(
            column,
            4,
            listOf(
                context.getString(R.string.player_position_low) to 0,
                context.getString(R.string.player_position_mid) to 1,
                context.getString(R.string.player_position_high) to 2
            ),
            positionPills
        ) { position ->
            AppPreferences.setDefaultSubtitlePosition(context, position)
            activity.subtitlePositionApplied(position)
            refresh()
        }

        if (PlayerTrackBridge.titleKey != null) {
            column.addView(label("", topMarginDp = 0))
            addPillRow(column, 4, listOf(context.getString(R.string.player_reset_show) to 1), null) {
                PlayerTrackBridge.forgetTitle(context)
                activity.onTitleAudioTuningCleared()
                refresh()
            }
        }

        // ── SKIPPING (F5) ─────────────────────────────────────────────
        column.addView(header(context.getString(R.string.player_section_skipping), topMarginDp = 16))
        skipLabel = label("", topMarginDp = 2).also { column.addView(it) }
        addPillGrid(
            column,
            4,
            listOf(
                context.getString(R.string.player_toggle_off) to false,
                context.getString(R.string.player_toggle_on) to true
            ),
            skipPills
        ) { enabled ->
            val type = activity.panelSkipType() ?: return@addPillGrid
            activity.setAutoSkipForKind(type, enabled) { refresh() }
        }
        skipNote = label("", topMarginDp = 4).also { column.addView(it) }
    }

    /** Re-renders every pill and label from the bridge's current state. */
    fun refresh() {
        if (refreshing) return
        refreshing = true
        try {
            PlayerTrackBridge.refreshAudioTracks()

            memory?.text = PlayerTrackBridge.inheritedLanguageSummary(context)
            // Pills paint what is PLAYING, not the stored signature: an
            // auto-picked audio track reads selected without any hand pick.
            val playingAudio = PlayerTrackBridge.audioTracks.firstOrNull { it.selected }
            val playingAudioLanguage = if (playingAudio != null) {
                playingAudio.language
            } else {
                PlayerTrackBridge.audioLanguage
            }
            audioPills.forEach { (view, code) ->
                stylePill(
                    view,
                    PlayerTrackBridge.languagePillSelected(playingAudioLanguage, code)
                )
            }
            // OFF and a drawing sidecar own the subtitle state; neither leaves
            // a language pill painted selected.
            val subtitlesOff = activity.subtitlesOffSelected()
            val externalSubtitle = activity.subtitleExternalDisplay()
            val subtitleLanguageLocked = PlayerTrackBridge.isKidsProfile()
            subtitlePills.forEach { (view, code) ->
                view.isEnabled = !subtitleLanguageLocked
                view.isFocusable = !subtitleLanguageLocked
                view.alpha = if (subtitleLanguageLocked) 0.35f else 1f
                stylePill(
                    view,
                    !subtitlesOff && externalSubtitle == null &&
                        PlayerTrackBridge.languagePillSelected(
                            PlayerTrackBridge.subtitleLanguage,
                            code
                        )
                )
            }
            subtitleStateLabel?.text = when {
                externalSubtitle != null ->
                    context.getString(R.string.player_sub_loaded, externalSubtitle)
                subtitlesOff -> context.getString(R.string.player_off)
                else -> context.getString(R.string.player_sub_none_loaded)
            }

            // A tunneled or bitstreaming session (see
            // NativePlayerActivity.audioPassthroughActive) never reaches the
            // PCM delay processor, so the pills are shown as unavailable rather
            // than writing a stored number that could not be heard. The stored
            // value stays in the bridge and comes back when passthrough ends.
            val audioDelayAvailable = activity.audioDelayAvailable()
            audioDelayPills.forEach { (view, _) ->
                view.isEnabled = audioDelayAvailable
                view.isFocusable = audioDelayAvailable
                view.alpha = if (audioDelayAvailable) 1f else 0.35f
            }
            audioDelayZeroPill?.let { stylePill(it, PlayerTrackBridge.audioDelayMs == 0) }
            audioOutputPills.forEach { (view, mode) ->
                stylePill(view, activity.audioOutputMode() == mode)
                view.contentDescription = view.text
            }
            speedPills.forEach { (view, speed) ->
                stylePill(view, activity.panelPlaybackSpeed() == speed)
                view.contentDescription = view.text
            }
            speedLiveNote?.visibility = if (activity.isLivePlayback()) View.VISIBLE else View.GONE
            downmixPills.forEach { (view, value) ->
                stylePill(view, PlayerTrackBridge.audioDownmix == value)
            }
            volumePills.forEach { (view, value) ->
                stylePill(view, PlayerTrackBridge.audioVolumeBoostDb == value)
            }
            nightModePills.forEach { (view, on) ->
                stylePill(view, AppPreferences.getAudioNightMode(context) == on)
            }
            nightStrengthPills.forEach { (view, stored) ->
                stylePill(view, AppPreferences.getAudioNightStrength(context) == stored)
            }
            dialogueValue?.text = PlayerAudioTuning.dialogueLevelText(
                context,
                PlayerTrackBridge.audioDialogueBoost
            )
            // Batch B2: explicit Passthrough with Night off paints the ordinary
            // tuning knobs bypassed; pressing one explains instead of pretending.
            val bypassedAlpha = if (activity.audioTuningBypassed()) 0.35f else 1f
            (downmixPills.map { it.first } +
                volumePills.map { it.first } +
                dialoguePads +
                listOfNotNull(dialogueValue)).forEach { view ->
                view.alpha = bypassedAlpha
            }

            val position = AppPreferences.getDefaultSubtitlePosition(context)
            positionPills.forEach { (view, index) -> stylePill(view, position == index) }

            // Both numbers come from the bridge because both are its to own
            // now: the subtitles panel's ± pads write there (so the offset is
            // remembered for the show), and the audio-delay pills above move
            // the other.
            syncLabel?.text = activity.getString(
                R.string.player_audio_delay_subtitle_offset,
                PlayerTrackBridge.audioDelayMs.toString(),
                PlayerTrackBridge.subtitleOffsetMs.toString()
            )

            rebuildTrackRows(force = false)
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
            label.text = context.getString(R.string.player_skipping_no_active_segment)
            skipPills.forEach { (view, _) -> view.visibility = View.GONE }
            skipNote?.text = ""
            skipNote?.visibility = View.GONE
            return
        }
        label.text = context.getString(
            R.string.player_skipping_current_kind,
            type.segmentNoun(context)
        )
        val canToggle = source?.buttonOnly != true &&
            (type == IntroDbMarkerType.Intro || type == IntroDbMarkerType.Recap ||
                type == IntroDbMarkerType.Credits || type == IntroDbMarkerType.Outro)
        skipPills.forEach { (view, enabled) ->
            view.visibility = if (canToggle) View.VISIBLE else View.GONE
            view.isEnabled = canToggle
            view.isFocusable = canToggle
            view.alpha = if (canToggle) 1f else 0.35f
            stylePill(view, canToggle && activity.autoSkipForKind(type) == enabled)
            view.contentDescription = view.text
        }
        val note = when {
            source?.buttonOnly == true ->
                context.getString(R.string.player_skipping_button_only_note)
            !canToggle -> context.getString(R.string.player_skipping_never_auto)
            else -> ""
        }
        skipNote?.text = note
        skipNote?.visibility = if (note.isBlank()) View.GONE else View.VISIBLE
    }

    /**
     * One press of the dialogue stepper's pads. From "Global" the step starts
     * at the level the global setting is actually on, so + is louder and -
     * quieter than what is playing now rather than dropping straight to Off;
     * stepping down past Off lands back on Global.
     *
     * The step itself is taken by the activity, not here: it is the one place
     * that also rebuilds a TUNNELED session when a step leaves neutral (see
     * NativePlayerActivity.restateAudioChainIfTunneling), and this panel is the
     * only stepper left for the control now that the bar's pair is gone, so a
     * press here has to go through it.
     */
    private fun stepDialogue(delta: Int) {
        activity.stepDialogueBoost(delta)
        refresh()
    }

    /**
     * Rebuilds the dynamic "specific track" rows only when the file's track list
     * actually changed — rebuilding on every layout pass would drop the focus the
     * user is navigating with.
     */
    private fun rebuildTrackRows(force: Boolean) {
        val column = trackColumn ?: return
        val tracks = PlayerTrackBridge.audioTracks
        val labels = tracks.map { it.label }

        if (!force && labels == trackLabels) {
            styleTrackRows(tracks)
            return
        }
        trackLabels = labels
        column.removeAllViews()
        trackPills.clear()

        if (tracks.isEmpty()) {
            column.addView(label(context.getString(R.string.player_listed_once), topMarginDp = 0))
            return
        }

        // "Default" = back to "any track in my language".
        addPillRow(column, 4, listOf(context.getString(R.string.player_default) to ""), trackPills) { signature ->
            PlayerTrackBridge.chooseAudioTrack(context, signature)
            refresh()
        }
        tracks.forEach { track ->
            addPillRow(column, 4, listOf(track.label to track.signature), trackPills) { signature ->
                PlayerTrackBridge.chooseAudioTrack(context, signature)
                refresh()
            }
        }
        styleTrackRows(tracks)
    }

    /**
     * Styling is by the playing track. "Default" is selected only when no track
     * is playing at all, so an auto-picked track never leaves Default lit.
     */
    private fun styleTrackRows(tracks: List<PlayerTrackBridge.AudioTrackOption>) {
        val playing = tracks.firstOrNull { it.selected }
        trackPills.forEach { (view, signature) ->
            val selected = if (playing != null) {
                playing.signature == signature
            } else {
                signature.isEmpty() && PlayerTrackBridge.audioTrackSignature.isBlank()
            }
            stylePill(view, selected)
        }
    }

    // ── View helpers, matched to the panel's XML rows ──────────────────────

    private fun <T> addPillGrid(
        column: LinearLayout,
        topMarginDp: Int,
        entries: List<Pair<String, T>>,
        sink: MutableList<Pair<TextView, T>>,
        onClick: (T) -> Unit
    ) = ui.addPillGrid(column, topMarginDp, entries, sink, onClick)

    private fun <T> addPillRow(
        column: LinearLayout,
        topMarginDp: Int,
        entries: List<Pair<String, T>>,
        sink: MutableList<Pair<TextView, T>>?,
        onClick: (T) -> Unit
    ) = ui.addPillRow(column, topMarginDp, entries, sink, onClick)

    private fun header(text: String, topMarginDp: Int): TextView = ui.header(text, topMarginDp)

    private fun label(text: String, topMarginDp: Int, sizeSp: Float = 11f): TextView =
        ui.label(text, topMarginDp, sizeSp)

    private fun stylePill(view: TextView, selected: Boolean) = ui.stylePill(view, selected)
}
