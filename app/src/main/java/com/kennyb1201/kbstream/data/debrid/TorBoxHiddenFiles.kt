package com.kennyb1201.kbstream.data.debrid

import android.content.Context

/**
 * D5: per-file delete is emulated locally because TorBox's API only deletes a
 * whole torrent/web download (deleting one WebDAV file also removes its whole
 * item). Hiding a file keeps the account item and its sibling files intact;
 * the key carries the item kind, id, file id and file name so a reused id
 * cannot hide a different file.
 */
internal object TorBoxHiddenFiles {

    private const val PREFS = "torbox_hidden_files"
    private const val KEY_HIDDEN = "hidden_keys"

    fun key(kind: TorBoxItemKind, itemId: Long, fileId: Int, fileName: String): String =
        "${kind.name}:$itemId:$fileId:$fileName"

    fun key(item: TorBoxItem, fileName: String, fileId: Int): String =
        key(item.kind, item.id, fileId, fileName)

    fun hidden(context: Context): Set<String> =
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(KEY_HIDDEN, emptySet())
            .orEmpty()
            .toSet()

    fun hide(context: Context, item: TorBoxItem, fileId: Int, fileName: String): Set<String> {
        val prefs = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val updated = prefs.getStringSet(KEY_HIDDEN, emptySet())
            .orEmpty()
            .toSet() + key(item, fileName, fileId)
        prefs.edit().putStringSet(KEY_HIDDEN, updated).apply()
        return updated
    }
}
