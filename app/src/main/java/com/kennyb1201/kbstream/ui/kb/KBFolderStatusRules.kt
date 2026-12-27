package com.kennyb1201.kbstream.ui.kb

import android.content.Context
import com.kennyb1201.kbstream.R

/**
 * The status line a KB folder shows when it drew no rails (spec 2026-11-30,
 * audit L4).
 *
 * The bug this closes: a folder whose every source failed reported "Nothing to
 * show in ... yet." - the empty-collection copy - with a RETRY button attached
 * to a message that did not suggest retrying. The loader now says which case it
 * is ([com.kennyb1201.kbstream.data.kb.KBFolderRails.allSourcesFailed]), and only
 * the copy was wrong: the error card, its icon and its RETRY action already
 * existed and are unchanged.
 *
 * The failure line is the copy the thrown-exception route already used, reused
 * rather than a new string: both routes now mean the same thing - the folder
 * could not be loaded - and the genuinely empty collection keeps its own copy.
 */
internal fun kbFolderEmptyCopy(
    folderTitle: String,
    allSourcesFailed: Boolean,
    context: Context
): String = if (allSourcesFailed) {
    context.getString(R.string.kb_folder_load_failed)
} else {
    context.getString(R.string.kb_folder_empty_named, folderTitle)
}
