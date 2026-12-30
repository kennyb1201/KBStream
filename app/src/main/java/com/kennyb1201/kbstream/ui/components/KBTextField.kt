package com.kennyb1201.kbstream.ui.components

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.browse.landFocusOn
import com.kennyb1201.kbstream.ui.screensaver.ScreensaverShellGate
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBIconSize
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.data.runCatchingCancellable

private val KBFieldShape = KBShapePill

/**
 * The shell's dead-press top-bar summon, lent to fields that opt in.
 *
 * Null by default and null everywhere off TV or outside the shell's armed gate.
 * A field reads it only when it is pinned as a screen's first focusable on a
 * screen that hosts the bar - never inside a dialog, overlay, or form.
 */
val LocalTopBarSummon: ProvidableCompositionLocal<(() -> Unit)?> = compositionLocalOf { null }

/**
 * How many lines a multiline [KBTextField] shows before it scrolls inside
 * itself.
 *
 * Four is the working compromise for the Playlist Setup lists: a primary URL
 * plus a couple of extras stays fully visible, and a long pasted list stops
 * growing before it pushes the form's RELOAD / IMPORT actions off the screen.
 * Shared with the touch twin (ui/components/touch/TouchTextField.kt) so both
 * surfaces bound the same way.
 */
internal const val MULTILINE_FIELD_MAX_LINES = 4

/**
 * The height [MULTILINE_FIELD_MAX_LINES] of `bodyMedium` needs, plus room for
 * the caret. A dp bound rather than a measured one: the field has to be able to
 * cap itself inside a Row that has already been measured by its caller.
 */
private val KBMultilineFieldMaxHeight = 96.dp

/**
 * Reads plain text from the system clipboard. Returns null silently when the
 * clipboard is empty/unreadable. Shared by every PASTE chip in the app (the
 * TV leanback keyboard has no paste action, so paste is an explicit button).
 */
fun readClipboardText(context: Context): String? =
    runCatchingCancellable {
        context.getSystemService(ClipboardManager::class.java)
            ?.primaryClip
            ?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)
            ?.text
            ?.toString()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }.getOrNull()

/**
 * The one text field used across the app: same rounded surface, same accent
 * focus border, same cursor, same IME behavior, same TV D-pad escape.
 *
 * Behavior contract (identical on every screen):
 *  - Enter / IME Done: hides the keyboard, clears focus, fires [onDone].
 *    Raw ENTER is intercepted because many TV IMEs never send the IME action.
 *  - D-pad Up/Down: hides the keyboard and moves focus out — the leanback IME
 *    otherwise swallows the D-pad and traps navigation.
 *  - [focusRequester]: lets a parent card/button raise the keyboard on OK.
 *  - [onFocusChanged]: lets callers persist on blur (e.g. save on navigate-away).
 *  - Paste: pair with [KBPasteChip] as a sibling in a Row (see screens).
 */
@Composable
fun KBTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    autoCorrectEnabled: Boolean = true,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    leading: (@Composable () -> Unit)? = null,
    onDone: (() -> Unit)? = null,
    onFocusChanged: ((Boolean) -> Unit)? = null,
    /**
     * Enter/Done normally commits AND drops focus (the field is "finished").
     * Inside modal overlays (playlist setup) dropping focus lets the next
     * key press fall through to controls behind the overlay, so callers can
     * keep focus on the field instead: commit + hide the IME, keep focus.
     */
    keepFocusOnDone: Boolean = false,
    /**
     * Whether gaining focus opens the system keyboard.
     *
     * On Fire TV the leanback IME is a full-screen overlay that takes the
     * D-pad for itself: while it is up nothing below it can be reached, and
     * Back only closes it onto the field it came from. Long TV forms (the
     * profile editor) pass false so focus alone never opens it — the field
     * takes focus silently, OK starts editing, and Done ends editing without
     * pushing focus somewhere else.
     */
    openKeyboardOnFocus: Boolean = true,
    /**
     * Whether leaving the field ends its editing session.
     *
     * Only for a field that shares one focus group with a list of OTHER
     * focusable controls — the guide's search overlay, where up to 40 result
     * cards sit below the query box. An editable [BasicTextField] asks for the
     * IME every time it takes focus, so a field that stays editable for the
     * whole life of the overlay re-opens the keyboard (a full-screen window on
     * Fire TV) every time the D-pad walks back over it while the user is
     * scrolling the hits — the results could only be reached by pressing Back,
     * and any move that crossed the field put the keyboard back up.
     *
     * With this on, the field is editable for its FIRST focus (so the keyboard
     * still comes up by itself when the overlay opens), and read-only from the
     * moment focus or Done leaves it. The keyboard then only returns when OK is
     * pressed on the field again, which is what keeps the rest of the screen
     * reachable while the list is being browsed.
     */
    closeKeyboardOnBlur: Boolean = false,
    /**
     * Reports the editing session as it starts and ends.
     *
     * Fired once with the initial value too, because a caller's guard is only
     * correct if it knows the session STARTED as well as that it ended. The
     * guide's search overlay uses it to tell whether a Back belongs to the
     * keyboard (close it, keep the results) or to the overlay (close it).
     */
    onEditingChanged: ((Boolean) -> Unit)? = null,
    /**
     * Ends the editing session when this value changes (any non-zero value).
     *
     * The counterpart of [onEditingChanged]: a caller that decides a Back
     * belongs to the keyboard must be able to end the session itself, or a Back
     * it kept would leave the field editable forever and no further Back could
     * ever reach the screen behind it.
     */
    endEditingSignal: Int = 0,
    /**
     * Whether the field holds a LIST, one entry per line, instead of a single
     * value.
     *
     * Playlist Setup's "one per line" fields are the callers: their label
     * promised a newline the single-line field could never insert, because
     * Enter was the IME's Done. Multiline changes what Enter and the D-pad mean
     * and nothing else - same surface, border, cursor and `String` value, and
     * the separators stay the parser's business (see GuideFiles).
     *
     * While a multiline field is being edited:
     *  - Enter inserts a newline at the caret instead of finishing the session;
     *  - D-pad Up/Down move the caret between lines, and only a caret already on
     *    the first/last line hands the press on to focus navigation;
     *  - Done/Back still end the session, and focus stays on the field.
     */
    multiline: Boolean = false,
    /**
     * Whether Left / Right leave the field for a neighbouring D-pad control
     * instead of moving the caret (follow-up 4, 2026-12-15).
     *
     * On a TV the key fields have the eye, Clear and PASTE chips beside them,
     * and the text field was swallowing Left/Right to move the caret - so the
     * chips could not be reached at all. Set by [KBSecretField] only: other
     * fields (a URL being edited, a playlist of lines) keep the caret keys.
     */
    horizontalFocusExit: Boolean = false,
    /**
     * Whether a dead Up / Left press asks the shell to open the app top bar.
     *
     * Opt in only for a screen's first focusable, on a screen that hosts the
     * bar, and never inside a dialog, overlay, or form. Requires the shell's
     * [LocalTopBarSummon] to be non-null and the field to be not editing.
     *
     * At an opted-in field, Left while not editing no longer moves the caret:
     * it steps focus or summons the bar. Editing restores caret Left in full.
     */
    summonTopBarOnDeadPress: Boolean = false,
    /** Persistent TalkBack label; a placeholder is not a label. */
    semanticsLabel: String? = null,
    /** Danger hairline and optional caption under the field. */
    isError: Boolean = false,
    errorText: String? = null,
    /** View-only: focus is allowed but no edit, IME, paste or clear action can change it. */
    readOnly: Boolean = false
) {
    var focused by remember { mutableStateOf(false) }
    // Manual mode starts inert: the field only becomes editable (and only then
    // asks for the IME) once OK is pressed on it. A read-only field never does.
    var editing by remember(readOnly) { mutableStateOf(openKeyboardOnFocus && !readOnly) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val topBarSummon = LocalTopBarSummon.current
    // The APP window's focus. False while another window owns it - and on Fire
    // TV the system keyboard is exactly such a window (see the blur rule
    // below). The WindowInfo itself is captured, not its value: the blur
    // callback reads it at press time, so a keyboard that takes the focus in
    // the same frame the field is blurred is still seen as the keyboard.
    val windowInfo = LocalWindowInfo.current

    // What [editing] goes back to once this field stops being the focused one.
    // True for the usual field: focus (re)opens the IME. False for manual mode
    // and for closeKeyboardOnBlur, where only an explicit OK starts a session.
    val editingWhenLeft = openKeyboardOnFocus && !closeKeyboardOnBlur

    fun finishEditing() {
        if (readOnly) {
            editing = false
            keyboardController?.hide()
            return
        }
        keyboardController?.hide()
        if (!editingWhenLeft) {
            // Manual mode / list-sharing field: end the session but KEEP focus,
            // so the D-pad carries on from here instead of jumping back to
            // whatever held focus before the field.
            editing = false
        } else if (!keepFocusOnDone) {
            focusManager.clearFocus()
        }
        onDone?.invoke()
    }

    // Ask for the IME whenever the field is BOTH editable and focused.
    //
    // Keyed on `focused` as well as `editing`, not just `editing`: the standard
    // field starts editable (openKeyboardOnFocus defaults true), so `editing`
    // does not change when focus arrives and this effect would never re-run on
    // first focus - the explicit show() was dead for exactly the fields that
    // are editable from the start. On Fire TV an app that delivers text through
    // the TV's IME connection (ATV Tools' "Send text") needs that connection to
    // exist, so a field whose implicit IME start never attached accepted no
    // pasted text.
    LaunchedEffect(editing, focused) {
        if (!readOnly && editing && focused) keyboardController?.show()
    }

    // Report the session outward (see [onEditingChanged]).
    LaunchedEffect(editing) { onEditingChanged?.invoke(editing) }

    // ...and honour a caller asking for it to end (see [endEditingSignal]).
    LaunchedEffect(endEditingSignal) {
        if (endEditingSignal > 0) {
            keyboardController?.hide()
            editing = false
        }
    }

    // A multiline field keeps its own caret: D-pad Up/Down must move INSIDE the
    // text, and that decision needs a selection offset the String overload
    // never exposes. The single-line field keeps the String overload and its
    // exact previous behavior; this state is simply unused by it.
    var caret by remember {
        mutableStateOf(TextFieldValue(value, TextRange(value.length)))
    }
    // Adopt writes that did not come from typing - the PASTE chip replaces the
    // whole value, a restored pref arrives after first composition - without
    // stomping the caret while the viewer is typing here.
    LaunchedEffect(value) {
        if (caret.text != value) caret = TextFieldValue(value, TextRange(value.length))
    }

    val fieldTextStyle = TextStyle(
        color = KBTextHi,
        fontSize = MaterialTheme.typography.bodyMedium.fontSize
    )

    // The plate, border, cursor and placeholder are shared by both variants;
    // only what a keypress MEANS differs between them.
    val fieldDecoration: @Composable (@Composable () -> Unit) -> Unit = { innerTextField ->
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(KBFieldShape)
                    .background(KBSurfaceRaised)
                    .border(
                        width = if (focused) 2.dp else 1.dp,
                        color = when {
                            isError -> KBDanger
                            focused -> KBAccent
                            else -> KBTextLo.copy(alpha = 0.20f)
                        },
                        shape = KBFieldShape
                    )
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                // A list starts at its first line rather than centred against a box
                // that has grown to several.
                verticalAlignment = if (multiline) Alignment.Top else Alignment.CenterVertically
            ) {
                if (leading != null) {
                    leading()
                    Spacer(modifier = Modifier.width(10.dp))
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        // Bounded growth: a long list scrolls INSIDE the field
                        // (BasicTextField keeps the caret in view) instead of
                        // pushing a form's actions off the screen.
                        .then(
                            if (multiline) Modifier.heightIn(max = KBMultilineFieldMaxHeight)
                            else Modifier
                        )
                ) {
                    if (value.isBlank()) {
                        Text(
                            text = placeholder,
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = if (multiline) MULTILINE_FIELD_MAX_LINES else 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    innerTextField()
                }
                if (focused) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(
                                if (editing) KBAccent else KBTextLo.copy(alpha = 0.45f),
                                CircleShape
                            )
                    )
                }
            }
            errorText?.takeIf { it.isNotBlank() }?.let { caption ->
                Text(
                    text = caption,
                    color = KBDanger,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(top = 4.dp, start = 4.dp)
                )
            }
        }
    }

    val fieldModifier = modifier
        .then(
            if (focusRequester != null) Modifier.focusRequester(focusRequester)
            else Modifier
        )
        .then(
            if (!semanticsLabel.isNullOrBlank() || (isError && !errorText.isNullOrBlank())) {
                Modifier.semantics {
                    semanticsLabel?.takeIf { it.isNotBlank() }?.let { contentDescription = it }
                    if (isError) errorText?.takeIf { it.isNotBlank() }?.let { error(it) }
                }
            } else {
                Modifier
            }
        )
        .onFocusChanged {
            focused = it.isFocused
            if (readOnly) editing = false
            // Blurring a manual-mode (or closeKeyboardOnBlur) field ends its
            // editing state, so it is inert again the next time the D-pad
            // lands on it instead of pulling the IME back up over whatever
            // the user navigated to.
            //
            // ...but only when the viewer actually went somewhere else in
            // THIS app. A blur that arrives while the app window is not the
            // focused window is the system keyboard taking the focus, not a
            // navigation: on Fire TV the leanback keyboard is a separate
            // window, and the field is blurred the moment it opens. Ending
            // the session there left the field readOnly while the IME was
            // still connected, so every letter pressed on that keyboard
            // landed nowhere and the box read blank - until ENTER on the
            // keyboard re-armed editing through the key handler below,
            // which is exactly the reported "blank until I hit enter".
            if (!it.isFocused && !editingWhenLeft && windowInfo.isWindowFocused) {
                editing = false
            }
            onFocusChanged?.invoke(it.isFocused)
        }
        .onPreviewKeyEvent { event ->
            if (readOnly || event.type != KeyEventType.KeyDown) {
                false
            } else {
                when (event.key) {
                    Key.DirectionLeft, Key.DirectionRight -> {
                        if (
                            event.key == Key.DirectionLeft &&
                            summonTopBarOnDeadPress &&
                            !editing &&
                            topBarSummon != null
                        ) {
                            val moved = focusManager.moveFocus(FocusDirection.Left)
                            if (moved) {
                                keyboardController?.hide()
                            } else {
                                topBarSummon()
                            }
                            true
                        } else if (!horizontalFocusExit) {
                            false
                        } else {
                            val moved = focusManager.moveFocus(
                                if (event.key == Key.DirectionRight) FocusDirection.Right
                                else FocusDirection.Left
                            )
                            if (moved) keyboardController?.hide()
                            moved
                        }
                    }
                    Key.DirectionDown -> {
                        // While editing a list, Down belongs to the caret: a
                        // viewer can type a second URL only if they can also
                        // walk onto it. Only a caret already on the last
                        // line falls through to focus navigation.
                        val walked = if (editing && multiline) {
                            moveCaretVertically(caret, 1)
                        } else {
                            null
                        }
                        if (walked != null) {
                            caret = walked
                            true
                        } else {
                            val moved = focusManager.moveFocus(FocusDirection.Down)
                            if (moved) {
                                keyboardController?.hide()
                                editing = editingWhenLeft
                            }
                            moved
                        }
                    }
                    Key.DirectionUp -> {
                        // Mirror of Down: the caret climbs the list first.
                        val walked = if (editing && multiline) {
                            moveCaretVertically(caret, -1)
                        } else {
                            null
                        }
                        if (walked != null) {
                            caret = walked
                            true
                        } else {
                            val moved = focusManager.moveFocus(FocusDirection.Up)
                            if (moved) {
                                keyboardController?.hide()
                                editing = editingWhenLeft
                                true
                            } else if (
                                summonTopBarOnDeadPress &&
                                !editing &&
                                topBarSummon != null
                            ) {
                                topBarSummon()
                                true
                            } else {
                                false
                            }
                        }
                    }
                    // OK on a remote. In manual mode it is what starts
                    // editing; in the default mode the IME owns it.
                    Key.DirectionCenter -> {
                        if (readOnly) {
                            false
                        } else if (editing) {
                            false
                        } else {
                            editing = true
                            true
                        }
                    }
                    Key.Enter, Key.NumPadEnter -> {
                        if (readOnly) {
                            false
                        } else if (!editing) {
                            editing = true
                            true
                        } else if (multiline) {
                            // The press belongs to the field's own text
                            // input, which inserts the newline at the caret.
                            // Swallowing it here is exactly what turned Enter
                            // into Done on the "one per line" lists.
                            false
                        } else {
                            finishEditing()
                            true
                        }
                    }
                    // Back while editing normally belongs to the IME (it
                    // closes the keyboard). When it reaches the app instead
                    // it must end editing, not fall through to the screen's
                    // back handler and drop the whole form — which is
                    // exactly what Fire OS does: its keyboard closes AND
                    // hands the press on, so one Back used to take the
                    // guide's search overlay with it. [closeKeyboardOnBlur]
                    // fields are included for that reason.
                    Key.Back -> {
                        if (editing && (!openKeyboardOnFocus || closeKeyboardOnBlur)) {
                            finishEditing()
                            true
                        } else {
                            false
                        }
                    }
                    else -> false
                }
            }
        }

    if (multiline) {
        BasicTextField(
            value = caret,
            onValueChange = { next ->
                caret = next
                if (next.text != value) {
                    ScreensaverShellGate.noteActivity()
                    onValueChange(next.text)
                }
            },
            readOnly = readOnly || !editing,
            singleLine = false,
            textStyle = fieldTextStyle,
            cursorBrush = SolidColor(KBAccent),
            keyboardOptions = KeyboardOptions(
                // Default, not Done: a list field's Enter has to insert a
                // newline. Done/Back still end the session through the key
                // handler above.
                imeAction = ImeAction.Default,
                keyboardType = keyboardType,
                autoCorrectEnabled = autoCorrectEnabled
            ),
            visualTransformation = visualTransformation,
            // Enter never reaches this: with a default IME action the keyboard
            // inserts the newline itself, and a raw ENTER is handed to the
            // field by the handler above (see the multiline arm there). A
            // keyboard that still offers a Done key ends the session here,
            // which is what the field has always promised Done would do.
            keyboardActions = KeyboardActions(onDone = { finishEditing() }),
            decorationBox = fieldDecoration,
            modifier = fieldModifier
        )
    } else {
        BasicTextField(
            value = value,
            onValueChange = { next ->
                if (next != value) ScreensaverShellGate.noteActivity()
                onValueChange(next)
            },
            readOnly = readOnly || !editing,
            singleLine = true,
            textStyle = fieldTextStyle,
            cursorBrush = SolidColor(KBAccent),
            keyboardOptions = KeyboardOptions(
                imeAction = ImeAction.Done,
                keyboardType = keyboardType,
                autoCorrectEnabled = autoCorrectEnabled
            ),
            visualTransformation = visualTransformation,
            keyboardActions = KeyboardActions(onDone = { finishEditing() }),
            decorationBox = fieldDecoration,
            modifier = fieldModifier
        )
    }
}

/**
 * The transformation a secret field draws through: password dots, or the plain
 * text once the viewer has asked to see it.
 *
 * Pure and public-to-the-module so the masking RULE is unit tested (see
 * KBSecretFieldMaskingTest) instead of only being read out of a composable this
 * module's test suite cannot run.
 */
internal fun secretFieldTransformation(revealed: Boolean): VisualTransformation =
    if (revealed) VisualTransformation.None else PasswordVisualTransformation()

/**
 * Moves a multiline field's caret one line up ([delta] -1) or down (+1),
 * keeping the column where it fits.
 *
 * Returns null when there is no such line - the caret is already on the first
 * or last one, or the text has a single line - which is the signal the key
 * handler uses to hand the press back to focus navigation. Getting this
 * distinction right is the whole point: without it a viewer could type a second
 * URL but never navigate onto it, because Down would jump to the next field
 * instead.
 *
 * Pure, so the RULE is unit tested (see KBMultilineFieldCaretTest) rather than
 * only being read out of a composable this module's test suite cannot run.
 */
internal fun moveCaretVertically(state: TextFieldValue, delta: Int): TextFieldValue? {
    val text = state.text
    val lines = text.split('\n')
    if (lines.size < 2) return null

    // Which line holds the caret, and how far into it.
    val caret = state.selection.start.coerceIn(0, text.length)
    var line = 0
    var column = caret
    while (line < lines.size - 1 && column > lines[line].length) {
        column -= lines[line].length + 1
        line++
    }

    val target = line + delta
    if (target !in lines.indices) return null

    var offset = column.coerceAtMost(lines[target].length)
    for (i in 0 until target) offset += lines[i].length + 1
    return state.copy(selection = TextRange(offset))
}

/**
 * Whether a revealed key goes back to dots.
 *
 * Reveal is a momentary check - "did I paste the right key" - and never a
 * state to leave behind, so the plaintext goes away as soon as focus holds
 * NEITHER the field NOR its reveal chip: moving on to the paste chip, another
 * row, or Back all re-mask it. The chip is itself a focusable node, so pressing
 * it must not count as having left the field - hence both halves, not just the
 * field's - or the reveal would cancel itself the instant it was asked for.
 */
internal fun shouldRemaskKey(fieldFocused: Boolean, toggleFocused: Boolean): Boolean =
    !fieldFocused && !toggleFocused

/**
 * Back on a chip beside a field hands focus back to that field (follow-up 4,
 * 2026-12-15). Without it Back on the eye / Clear / PASTE chip fell through to
 * the screen's back handler and left the Settings page.
 */
private fun backToFieldKey(backToField: FocusRequester?): Modifier =
    if (backToField == null) {
        Modifier
    } else {
        Modifier.onPreviewKeyEvent { event ->
            if (event.type == KeyEventType.KeyDown && event.key == Key.Back) {
                runCatching { backToField.requestFocus() }.isSuccess
            } else {
                false
            }
        }
    }

/**
 * The one paste button used next to every URL/key field: reads the shared
 * clipboard helper and hands the text to [onPaste]. Silently ignores an
 * empty clipboard. Focusable, so D-pad Right from the field reaches it.
 * Icon-only: the clipboard glyph reads universally, and the label was
 * redundant next to fields whose placeholder already says what goes in.
 *
 * [backToField] makes Back return focus to the field beside it instead of
 * leaving the screen.
 */
@Composable
fun KBPasteChip(
    onPaste: (String) -> Unit,
    modifier: Modifier = Modifier,
    backToField: FocusRequester? = null,
    /** Batch G5: a one-per-line extras chip announces "Paste a new line". */
    contentDescription: String? = null
) {
    val context = LocalContext.current
    KBCard(
        onClick = {
            readClipboardText(context)?.let(onPaste)
        },
        modifier = modifier.then(backToFieldKey(backToField))
    ) {
        Icon(
            imageVector = Icons.Filled.ContentPaste,
            contentDescription = contentDescription
                ?: stringResource(R.string.app_paste_from_clipboard),
            tint = KBTextLo,
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 9.dp)
                .size(KBIconSize.sm)
        )
    }
}

/**
 * A [KBTextField] for a SECRET - an API key - masked by default, with a
 * focusable reveal chip beside it that shows the plaintext for a look.
 *
 * Masking is presentation only: [value] and [onValueChange] are the real key
 * string, unchanged, and only what is DRAWN goes through
 * [secretFieldTransformation]. Saving, pasting and verifying therefore keep
 * handling the actual key (the status line still reads "Saved"/"Connected"
 * off it), and the dots are a display the viewer can step out of rather than a
 * value this component owns. Nothing here logs, copies or persists the
 * plaintext: the reveal state is UI state (a `remember`, never
 * `rememberSaveable`) and the reveal goes back to dots on focus loss (see
 * [shouldRemaskKey]), so re-entering the screen always comes up masked.
 *
 * Takes the field's place in the caller's Row: pass the `weight(1f)` the field
 * used to take, and keep the [KBPasteChip] beside it as before.
 */
@Composable
fun KBSecretField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onDone: (() -> Unit)? = null,
    onFocusChanged: ((Boolean) -> Unit)? = null,
    /**
     * Forwarded to the field: a masked field inside a modal form keeps focus on
     * Done rather than letting the next Down escape behind the form (the sync
     * sign-in is the one such caller).
     */
    keepFocusOnDone: Boolean = false,
    /**
     * Forwarded to the inner [KBTextField]. False makes an inline TV field
     * focus silently and start editing only on OK/click, so D-pad scrolling
     * across it does not raise the system keyboard. The default (true) keeps
     * deliberate-open prompts auto-opening the keyboard.
     */
    openKeyboardOnFocus: Boolean = true,
    /**
     * Whether the eye chip exists at all. False for a field a viewer must not
     * be able to read back (a kids profile's API-key cards, see m11): the value
     * stays masked and the chip that would unmask it is not composed, so there
     * is no press - and no focus stop - that shows the secret.
     */
    revealable: Boolean = true,
    /** View-only: focus is allowed but the value cannot be edited, pasted or cleared. */
    readOnly: Boolean = false,
    /**
     * The tracker/key name read by TalkBack for the masked field (Trackers G4).
     */
    semanticsLabel: String? = null,
    /**
     * The Clear chip's action (follow-up 4, 2026-12-15), drawn beside the eye
     * whenever the field holds something. Null leaves the chip out (a field
     * that is not a stored key). The caller clears and commits its own value;
     * the chip then hands focus back to the field.
     */
    onClear: (() -> Unit)? = null
) {
    var revealed by remember(revealable) { mutableStateOf(false) }
    var fieldFocused by remember { mutableStateOf(false) }
    var chipFocused by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val clearCancelFocus = remember { FocusRequester() }

    LaunchedEffect(fieldFocused, chipFocused) {
        if (shouldRemaskKey(fieldFocused, chipFocused)) revealed = false
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        revealed = false
        confirmClear = false
    }
    LaunchedEffect(value) { if (value.isEmpty()) confirmClear = false }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        KBTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = placeholder,
            modifier = Modifier.weight(1f),
            focusRequester = focusRequester,
            semanticsLabel = semanticsLabel,
            visualTransformation = secretFieldTransformation(revealed),
            onDone = onDone,
            keepFocusOnDone = keepFocusOnDone,
            openKeyboardOnFocus = openKeyboardOnFocus,
            // Left / Right leave the field for the chips beside it (follow-up 4).
            horizontalFocusExit = true,
            onFocusChanged = { focused ->
                fieldFocused = focused
                onFocusChanged?.invoke(focused)
            },
            readOnly = readOnly
        )
        if (revealable) {
            Spacer(modifier = Modifier.width(8.dp))
            KBRevealChip(
                revealed = revealed,
                onToggle = { revealed = !revealed },
                backToField = focusRequester,
                onFocusChanged = { chipFocused = it }
            )
        }
        if (onClear != null && value.isNotEmpty()) {
            Spacer(modifier = Modifier.width(8.dp))
            KBClearChip(
                onClear = { confirmClear = true },
                backToField = focusRequester
            )
        }
    }
    val clearAction = onClear
    if (confirmClear && clearAction != null) {
        LaunchedEffect(Unit) {
            landFocusOn(clearCancelFocus)
        }
        androidx.compose.ui.window.Dialog(onDismissRequest = { confirmClear = false }) {
            val body: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
                Text(
                    text = stringResource(R.string.settings_clear_key_confirm_body),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium
                )
                Row(
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(top = 10.dp)
                ) {
                    KBButton(
                        label = stringResource(R.string.action_cancel),
                        modifier = Modifier.focusRequester(clearCancelFocus),
                        onClick = { confirmClear = false }
                    )
                    KBButton(
                        label = stringResource(R.string.addons_clear),
                        danger = true,
                        onClick = {
                            confirmClear = false
                            clearAction()
                        }
                    )
                }
            }
            KBDialogPanel(
                title = stringResource(R.string.settings_clear_key_confirm_title),
                content = body
            )
        }
    }
}

/**
 * The eye that reveals a masked key, beside it - the [KBPasteChip] pattern.
 *
 * Focusable (a [KBCard] like every other chip), so D-pad Right from the field
 * reaches it and OK reveals. Its contentDescription reports the STATE, not
 * just the glyph, so the reveal is announced as "Show API key"/"Hide API key"
 * rather than as an unlabelled eye - the D-pad user cannot see the icon change.
 * The glyph itself follows the same convention the catalog builder's visibility
 * control uses: the icon shows which way the press will go.
 */
@Composable
fun KBRevealChip(
    revealed: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    onFocusChanged: ((Boolean) -> Unit)? = null,
    backToField: FocusRequester? = null
) {
    KBCard(
        onClick = onToggle,
        modifier = modifier
            .onFocusChanged { onFocusChanged?.invoke(it.isFocused) }
            .then(backToFieldKey(backToField))
    ) {
        Icon(
            imageVector = if (revealed) Icons.Filled.Visibility
            else Icons.Filled.VisibilityOff,
            contentDescription = if (revealed) "Hide API key" else "Show API key",
            tint = if (revealed) KBAccentText else KBTextLo,
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 9.dp)
                .size(KBIconSize.sm)
        )
    }
}

/**
 * The Clear chip beside a masked key (follow-up 4, 2026-12-15).
 *
 * A full diagnostics paste once landed in a key field with no way to take it
 * back out on TV. Focusable like the eye and PASTE chips, announced as "Clear
 * key", and Back returns focus to the field beside it. The caller clears and
 * commits its own value; once the field is empty the chip leaves composition,
 * so the press hands focus back to the field first.
 */
@Composable
fun KBClearChip(
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    backToField: FocusRequester? = null
) {
    KBCard(
        onClick = {
            onClear()
            runCatching { backToField?.requestFocus() }
        },
        modifier = modifier.then(backToFieldKey(backToField))
    ) {
        Icon(
            imageVector = Icons.Filled.Close,
            contentDescription = stringResource(R.string.app_clear_key),
            tint = KBTextLo,
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 9.dp)
                .size(KBIconSize.sm)
        )
    }
}
