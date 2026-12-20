package com.kennyb1201.kbstream.ui.player

import android.content.Context
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

/**
 * Creates the media-session transport player outside [PlaybackLibraryService]
 * so the service never owns a private ExoPlayer (Batch MediaSession).
 */
internal object PlaybackSessionPlayerFactory {
    fun create(context: Context): Player = ExoPlayer.Builder(context).build()
}
