package com.kennyb1201.kbstream.data.addon

/**
 * Which add-ons auto-play may ask (spec 2026-12-14, F1/F2).
 *
 * Kenny's ask: a Settings choice of All or individual add-ons, for AUTOPLAY
 * only. The manual source list is untouched - an add-on left out of autoplay
 * still shows its rows when the picker is open, and can still be pressed there.
 *
 * Identity is the install, not the name: the key is the install's manifest URL,
 * which is the one field [AddonManager] already uses to tell two installs apart
 * (two AIOStreams configurations share a manifest id and differ only by URL -
 * see AddonManager.updateAddonFromManifest). A rename, whether by the viewer's
 * custom name or by the manifest itself, therefore cannot move a tick.
 *
 * A reinstall at the SAME manifest URL is the same install, so a Custom
 * selection keeps its tick; a reinstall anywhere else is a new install and comes
 * up unticked. A stored key whose add-on is gone names nothing installed, so it
 * is ignored by [pool] rather than clearing the selection - uninstalling one
 * add-on must not silently widen autoplay to every other one.
 *
 * Pure and generic: it is answered from the installed list plus two strings, and
 * it works on any row type through a key reader, so the rules are tested without
 * a manager, a store, Moshi models, or a device.
 */
object AutoplayAddonPool {

    /** Every enabled stream add-on is asked. The default, and today's behaviour. */
    const val MODE_ALL = "all"

    /** Only the add-ons whose install key is in [Selection.keys] are asked. */
    const val MODE_CUSTOM = "custom"

    /** How stored keys are joined, the same way the sports sets are stored. */
    const val KEY_SEPARATOR = "\n"

    /** The pool word `autoplay.start` prints for All. */
    const val WORD_ALL = "all"

    /**
     * The viewer's choice: a mode and, under [MODE_CUSTOM], the install keys it
     * names.
     *
     * A custom selection with no keys is not a state this app can be in: the
     * last untick returns to [MODE_ALL] (see [withRow]), which is the pinned
     * answer to "what happens when everything is unticked" - autoplay that may
     * ask nothing would leave a press with no source at all, and the source list
     * is what that press would have opened anyway.
     */
    data class Selection(
        val mode: String = MODE_ALL,
        val keys: Set<String> = emptySet()
    ) {
        val isCustom: Boolean get() = mode == MODE_CUSTOM && keys.isNotEmpty()

        /** Normalised: anything that is not a real custom selection reads as All. */
        fun normalised(): Selection =
            if (isCustom) Selection(MODE_CUSTOM, keys) else ALL
    }

    /** All add-ons, the default. */
    val ALL = Selection(MODE_ALL)

    /** The install key stored for a row: the stable hash of its manifest URL. */
    fun keyOf(manifestUrl: String?): String = AddonIdentity.keyOf(manifestUrl)

    /** Reads the stored mode and key string ([KEY_SEPARATOR]-joined), migrating legacy URLs. */
    fun read(mode: String?, storedKeys: String?): Selection =
        read(
            mode = mode,
            keys = storedKeys
                ?.split(KEY_SEPARATOR)
                ?.map { AddonIdentity.migrateStoredKey(it) }
                ?.filter { it.isNotEmpty() }
                .orEmpty()
        )

    /** Reads a mode and key collection, dropping the blanks. */
    fun read(mode: String?, keys: Collection<String>): Selection =
        Selection(
            mode = if (mode?.trim() == MODE_CUSTOM) MODE_CUSTOM else MODE_ALL,
            keys = keys.map { AddonIdentity.migrateStoredKey(it) }.filter { it.isNotEmpty() }.toSet()
        ).normalised()

    /** The stored form of [selection]'s keys, sorted so the blob value is stable. */
    fun encode(selection: Selection): String =
        selection.normalised().keys.sorted().joinToString(KEY_SEPARATOR)

    /**
     * The add-ons auto-play may ask.
     *
     * [addons] is every enabled stream add-on, in the manager's own order, so the
     * answer keeps that order - the walk, the fast-good window and the ranker all
     * read the list positionally.
     */
    fun <T> pool(addons: List<T>, selection: Selection, keyOf: (T) -> String): List<T> {
        val chosen = selection.normalised()
        if (!chosen.isCustom) return addons
        return addons.filter { keyOf(it).trim() in chosen.keys }
    }

    /**
     * The rows that read as TICKED while this selection is on screen.
     *
     * Under All every installed row is ticked, because All means every add-on -
     * the checklist shows the truth it is about to change, rather than an empty
     * list behind a master row that is on.
     */
    fun tickedRows(selection: Selection, rowKeys: List<String>): Set<String> {
        val rows = rowKeys.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        return if (selection.normalised().isCustom) selection.keys.intersect(rows) else rows
    }

    /**
     * One row's tick change. The LAST untick returns to All (pinned).
     *
     * Every other route out of "nothing ticked" would either strand a press
     * (autoplay asking no add-on) or invent a silent fallback the value label
     * would contradict. Going back to All is the one outcome the row above can
     * say out loud, and the dialog's copy says it.
     */
    fun withRow(
        selection: Selection,
        rowKeys: List<String>,
        key: String,
        ticked: Boolean
    ): Selection {
        val wanted = key.trim()
        if (wanted.isEmpty()) return selection.normalised()
        val next = tickedRows(selection, rowKeys).let {
            if (ticked) it + wanted else it - wanted
        }
        return if (next.isEmpty()) ALL else Selection(MODE_CUSTOM, next)
    }

    /** The master row: on is All, off is Custom with every installed row ticked. */
    fun withMaster(rowKeys: List<String>, on: Boolean): Selection =
        if (on) {
            ALL
        } else {
            Selection(
                mode = MODE_CUSTOM,
                keys = rowKeys.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            ).normalised()
        }

    /** The row's value: "All", or "Custom (2)". */
    fun valueLabel(selection: Selection): String {
        val chosen = selection.normalised()
        return if (!chosen.isCustom) "All" else "Custom (${chosen.keys.size})"
    }

    /** The pool word for the press's diagnostics: `all` or `custom(n)`. */
    fun poolWord(selection: Selection, poolSize: Int): String =
        if (!selection.normalised().isCustom) WORD_ALL else "custom($poolSize)"

    /**
     * Whether a remembered play may still replay under this selection (F2).
     *
     * A replay asks no add-on at all, so it is the one launch the pool filter
     * cannot see: a link remembered from an add-on the viewer has since left out
     * of autoplay would start anyway, and "PenguPlay is never auto-picked" would
     * be false for up to three hours. It resolves fresh instead.
     *
     * [playedAddonLabel] is the add-on name the resolve recorded for the row that
     * played; [selectedNames] is every name the SELECTED installs hold (manifest
     * name and custom name). A blank or unknown label is NOT allowed: the pool
     * cannot prove the row belongs to it, and the safe direction is one resolve.
     *
     * Names are compared case-insensitively because a name is all the cache
     * keeps. Two installs of one add-on share a manifest name, so a match means
     * "an install of this add-on is selected" - which is the truth the cache can
     * speak to.
     */
    fun replayAllowed(
        playedAddonLabel: String?,
        selection: Selection,
        selectedNames: Collection<String>
    ): Boolean {
        if (!selection.normalised().isCustom) return true
        val wanted = playedAddonLabel?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return false
        return selectedNames.any { it.trim().lowercase() == wanted }
    }
}
