package com.kennyb1201.kbstream.widget

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.kennyb1201.kbstream.MainActivity
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.spoiler.SpoilerFree
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.data.widget.CwWidgetStore

/**
 * Dynamic resume shortcuts (Batch Q, fifth sweep).
 *
 * Publishes up to four Continue Watching rows for the active profile. A
 * snapshot written for another profile is never published, so a shortcut can
 * not leak another profile's title or progress.
 */
internal object ShortcutPublisher {
    private const val MAX_SHORTCUTS = 4

    fun sync(context: Context) {
        val app = context.applicationContext
        runCatching {
            val activeProfile = ProfileStorage.activeProfileId(app)
            val state = CwWidgetStore.read(app, activeProfileId = activeProfile)
            val snapshotProfile = state.snapshot?.profileId
            if (activeProfile != null && snapshotProfile != null && snapshotProfile != activeProfile) {
                ShortcutManagerCompat.removeAllDynamicShortcuts(app)
                return@runCatching
            }
            val rows = state.rows.take(MAX_SHORTCUTS)
            if (rows.isEmpty()) {
                ShortcutManagerCompat.removeAllDynamicShortcuts(app)
                return@runCatching
            }
            val shortcuts = rows.mapIndexed { index, row ->
                val fillIn = CwWidgetTap.rowFillIn(row, index).apply {
                    setClass(app, MainActivity::class.java)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
                // Batch E3: spoiler-free masks an unstarted episode's own
                // title here too; the show title and app icon carry the card.
                val hidesEpisode = SpoilerFree.hidesIdentity(
                    enabled = runCatching { AppPreferences.getSpoilerFree(app) }.getOrDefault(false),
                    watched = false,
                    started = row.isResume
                )
                val label = row.showTitle.ifBlank {
                    if (hidesEpisode) "" else row.episodeTitle.orEmpty()
                }.ifBlank { "Continue watching" }
                ShortcutInfoCompat.Builder(app, "resume:${row.parentType}:${row.parentId}")
                    .setShortLabel(label.take(40))
                    .setLongLabel(label)
                    .setIcon(IconCompat.createWithResource(app, R.mipmap.ic_launcher))
                    .setIntent(fillIn)
                    .setRank(index)
                    .build()
            }
            if (ProfileStorage.activeProfileId(app) != activeProfile) {
                ShortcutManagerCompat.removeAllDynamicShortcuts(app)
                return@runCatching
            }
            ShortcutManagerCompat.setDynamicShortcuts(app, shortcuts)
        }
    }

    fun clear(context: Context) {
        runCatching { ShortcutManagerCompat.removeAllDynamicShortcuts(context.applicationContext) }
    }
}
