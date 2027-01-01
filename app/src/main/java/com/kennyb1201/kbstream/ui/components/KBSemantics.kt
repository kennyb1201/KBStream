package com.kennyb1201.kbstream.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics

/**
 * Batch K (fifth sweep, finish partials): the app's shared TalkBack semantics
 * primitives. These are semantics-only modifiers - they never change layout,
 * focus order or the D-pad graph.
 */
data class KBCustomAction(
    val label: String,
    val enabled: Boolean = true,
    val destructive: Boolean = false,
    val onAction: () -> Unit
)

/** Marks a text node as a heading for TalkBack navigation. */
fun Modifier.kbHeading(): Modifier = semantics { heading() }

/** Names the pane a dialog or sheet owns, keeping focus inside its window. */
fun Modifier.kbPaneTitle(title: String): Modifier =
    if (title.isBlank()) this else semantics { paneTitle = title }

/** One merged TalkBack stop for a tile/card, with its secondary actions. */
fun Modifier.kbCardSemantics(
    actions: List<KBCustomAction> = emptyList(),
    moreActionsLabel: String? = null,
    onMoreActions: (() -> Unit)? = null,
    semanticsRole: Role = Role.Button
): Modifier = this
    .semantics(mergeDescendants = true) { role = semanticsRole }
    .kbCustomActions(
        actions = actions,
        moreActionsLabel = moreActionsLabel,
        onMoreActions = onMoreActions
    )

/**
 * Exposes long-press / context-menu actions to TalkBack in the same order as
 * the visual menu. Disabled entries stay listed and say so; destructive
 * entries are marked so they are never mistaken for a harmless action.
 */
fun Modifier.kbCustomActions(
    actions: List<KBCustomAction>,
    moreActionsLabel: String? = null,
    onMoreActions: (() -> Unit)? = null
): Modifier {
    if (actions.isEmpty() && onMoreActions == null) return this
    val exposed = buildList {
        actions.forEach { action ->
            if (action.enabled) addAll(action.asComposeActions())
            else add(CustomAccessibilityAction(PosterMenuText.unavailable(action.label)) { false })
        }
        if (onMoreActions != null) {
            // Round 2 C1: no default-argument lookup per invocation. Cards pass
            // the hoisted bundle label; only a bare call without one resolves here.
            val label = moreActionsLabel ?: PosterMenuText.moreActions()
            add(
                CustomAccessibilityAction(label) {
                    onMoreActions()
                    true
                }
            )
        }
    }
    return semantics { customActions = exposed }
}

private fun KBCustomAction.asComposeActions(): List<CustomAccessibilityAction> {
    val spoken = if (destructive) PosterMenuText.destructive(label) else label
    return listOf(
        CustomAccessibilityAction(spoken) {
            onAction()
            true
        }
    )
}
