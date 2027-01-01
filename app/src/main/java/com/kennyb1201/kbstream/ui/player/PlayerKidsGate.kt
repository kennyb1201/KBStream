package com.kennyb1201.kbstream.ui.player

import android.app.AlertDialog
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.sync.KidsGate
import com.kennyb1201.kbstream.data.sync.KidsTimeGuard
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.ui.profiles.ParentPinPromptMode
import com.kennyb1201.kbstream.ui.profiles.ParentPinSubmit
import com.kennyb1201.kbstream.ui.profiles.parentPinPromptSpec
import com.kennyb1201.kbstream.ui.profiles.submitParentPin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Batch C1: the in-player half of the Settings B1 parent-PIN gate.
 *
 * The two player activities are native Android Views, not Compose, so Settings'
 * Compose dialog cannot be shown here. The rules, the prompt mode and the
 * submission decision are still the Profiles B1 helpers - this file only owns
 * the View dialog and the per-profile session unlock.
 *
 * Constants are shared with the Settings search keys ([SettingsSearchIndex]) so
 * the in-player rows and their Settings rows are one classified denominator.
 */
internal object PlayerKidsGateRules {
    const val KEY_BUFFER = "video.network-buffer"
    const val KEY_AUTOPLAY_NEXT = "playback.autoplay-next"
    const val KEY_TUNNELING = "video.tunneling"
    const val KEY_NIGHT_MODE = "video.night-mode"
    const val KEY_AUDIO_OUTPUT = "video.audio-output"
    const val KEY_SKIP_SEGMENTS = "playback.skip-segments"
    const val KEY_SKIP_INTROS = "playback.skip-intros"
    const val KEY_SKIP_RECAPS = "playback.skip-recaps"
    const val KEY_SKIP_CREDITS = "playback.skip-credits"
    const val KEY_SKIP_OUTROS = "playback.skip-outros"
    const val KEY_HIDDEN_SKIP_SEGMENTS = "playback.hidden-skip-segments"

    /** F4: every segment/chapter skip write shares the kids PIN lock. */
    internal val SKIPPING_ROW_KEYS: Set<String> = setOf(
        KEY_SKIP_SEGMENTS,
        KEY_SKIP_INTROS,
        KEY_SKIP_RECAPS,
        KEY_SKIP_CREDITS,
        KEY_SKIP_OUTROS,
        KEY_HIDDEN_SKIP_SEGMENTS
    )

    /** F4/F5: the lock key for one segment kind's auto-skip toggle. */
    fun skipKeyFor(type: IntroDbMarkerType): String = when (type) {
        IntroDbMarkerType.Intro -> KEY_SKIP_INTROS
        IntroDbMarkerType.Recap -> KEY_SKIP_RECAPS
        IntroDbMarkerType.Credits -> KEY_SKIP_CREDITS
        IntroDbMarkerType.Outro -> KEY_SKIP_OUTROS
        else -> KEY_SKIP_SEGMENTS
    }

    /** Global/audio-display writes that require a parent PIN on kids profiles. */
    internal val GATED_WRITES: Set<String> = setOf(
        KEY_BUFFER,
        KEY_AUTOPLAY_NEXT,
        KEY_TUNNELING,
        KEY_NIGHT_MODE,
        KEY_AUDIO_OUTPUT,
        KEY_SKIP_SEGMENTS,
        KEY_SKIP_INTROS,
        KEY_SKIP_RECAPS,
        KEY_SKIP_CREDITS,
        KEY_SKIP_OUTROS,
        KEY_HIDDEN_SKIP_SEGMENTS
    )

    fun requiresPin(profile: ProfileManager.Profile?, key: String): Boolean =
        profile != null &&
            !profile.guest &&
            KidsGate.isKids(profile) &&
            key in GATED_WRITES
}

/** One unlock per active profile per player session; cleared on profile change. */
internal class PlayerKidsGateState {
    private var lastProfileId: String? = null
    private var verifiedProfileId: String? = null

    fun gate(
        activity: ComponentActivity,
        key: String,
        action: () -> Unit
    ) {
        val profile = ProfileManager.activeProfile.value
        if (lastProfileId != profile?.id) {
            lastProfileId = profile?.id
            verifiedProfileId = null
        }
        if (!PlayerKidsGateRules.requiresPin(profile, key) ||
            verifiedProfileId == profile?.id
        ) {
            action()
            return
        }
        showPlayerParentPinPrompt(activity, profile) {
            verifiedProfileId = profile?.id
            action()
        }
    }

    internal fun reset() {
        lastProfileId = null
        verifiedProfileId = null
    }
}

/**
 * View-based parent PIN prompt using the existing localized prompt strings and
 * [submitParentPin]. Cancel or back leaves every gated value untouched.
 */
private fun showPlayerParentPinPrompt(
    activity: ComponentActivity,
    profile: ProfileManager.Profile?,
    onVerified: () -> Unit
) {
    if (activity.isFinishing || activity.isDestroyed) return
    val spec = parentPinPromptSpec(
        gated = true,
        credentialExists = KidsGate.hasCredential(profile)
    )
    val pad = (16 * activity.resources.displayMetrics.density).toInt()
    val fieldPad = (12 * activity.resources.displayMetrics.density).toInt()
    val errorColor = 0xFFFF6B6B.toInt()
    val hintColor = 0xFF9E9E9E.toInt()

    fun pinField(hintRes: Int): EditText = EditText(activity).apply {
        hint = activity.getString(hintRes)
        setHintTextColor(hintColor)
        setTextColor(0xFFFFFFFF.toInt())
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        filters = arrayOf(InputFilter.LengthFilter(4))
        isSingleLine = true
        textSize = 20f
        setPadding(fieldPad, fieldPad, fieldPad, fieldPad)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = (8 * activity.resources.displayMetrics.density).toInt()
        }
    }

    val currentField = if (spec.askCurrentPin) pinField(R.string.trakt_pin_placeholder) else null
    val newField = if (spec.askNewPin) pinField(R.string.trakt_new_pin_placeholder) else null
    val confirmField = if (spec.askNewPin) pinField(R.string.trakt_confirm_pin_placeholder) else null

    val content = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(pad, pad / 2, pad, 0)
        currentField?.let { addView(it) }
        newField?.let { addView(it) }
        confirmField?.let { addView(it) }
    }
    val errorView = TextView(activity).apply {
        setTextColor(errorColor)
        textSize = 13f
        visibility = View.GONE
        setPadding(0, fieldPad / 2, 0, 0)
    }
    content.addView(errorView)

    val dialog = AlertDialog.Builder(activity)
        .setTitle(R.string.profile_picker_parent_pin_title)
        .setMessage(
            if (spec.mode == ParentPinPromptMode.VERIFY) {
                R.string.app_parent_pin_to_unlock
            } else {
                R.string.trakt_parent_pin_create_body
            }
        )
        .setView(content)
        .setNegativeButton(R.string.action_cancel) { dialog, _ -> dialog.dismiss() }
        .setPositiveButton(R.string.action_save) { _, _ -> }
        .create()

    var cancelled = false
    dialog.setOnCancelListener { cancelled = true }
    dialog.setOnDismissListener { cancelled = true }
    dialog.show()
    val positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
    positive.setOnClickListener {
        val current = currentField?.text?.toString().orEmpty()
        val new = newField?.text?.toString().orEmpty()
        val confirm = confirmField?.text?.toString().orEmpty()
        positive.isEnabled = false
        errorView.visibility = View.GONE
        activity.lifecycleScope.launch {
            val result = withContext(Dispatchers.Default) {
                submitParentPin(
                    spec = spec,
                    gateTarget = profile,
                    currentPin = current,
                    newPin = new,
                    confirmPin = confirm,
                    writePin = { pin -> KidsTimeGuard.setParentPin(pin) }
                )
            }
            if (cancelled) return@launch
            when (result) {
                is ParentPinSubmit.Accepted -> {
                    dialog.dismiss()
                    onVerified()
                }
                is ParentPinSubmit.Rejected -> {
                    errorView.text = result.message
                    errorView.visibility = View.VISIBLE
                    positive.isEnabled = true
                    currentField?.text?.clear()
                    currentField?.requestFocus()
                }
            }
        }
    }
    currentField?.requestFocus()
}
