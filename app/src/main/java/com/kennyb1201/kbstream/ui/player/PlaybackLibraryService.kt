package com.kennyb1201.kbstream.ui.player

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.collect.ImmutableList
import com.kennyb1201.kbstream.MainActivity
import com.kennyb1201.kbstream.data.widget.CwWidgetStore

/**
 * Batch P media-session + library service (fifth sweep).
 *
 * Owns one media3 session (engine-agnostic transport) and exposes the active
 * profile's Continue Watching rows to Android Auto / Wear through the
 * MediaLibraryService surface. Rows come from the already profile-scoped,
 * kids-filtered widget snapshot, never from another profile. Playback keeps
 * running through the foreground media notification while the screen is off.
 */
class PlaybackLibraryService : MediaLibraryService() {

    private var player: Player? = null
    private var session: MediaLibrarySession? = null

    override fun onCreate() {
        super.onCreate()
        // Bind to the active Native player; never create a private ExoPlayer.
        val exo = PlaybackEngineBridge.activePlayer()
        if (exo == null) {
            stopSelf()
            return
        }
        player = exo
        val activityIntent = Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
        }
        val pending = PendingIntent.getActivity(
            this,
            REQUEST_ACTIVITY,
            activityIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        session = MediaLibrarySession.Builder(
            this,
            exo,
            object : MediaLibrarySession.Callback {
                override fun onGetLibraryRoot(
                    session: MediaLibrarySession,
                    browser: MediaSession.ControllerInfo,
                    params: MediaLibraryService.LibraryParams?
                ): ListenableFuture<LibraryResult<MediaItem>> =
                    Futures.immediateFuture(LibraryResult.ofItem(rootItem(), params))

                override fun onGetChildren(
                    session: MediaLibrarySession,
                    browser: MediaSession.ControllerInfo,
                    parentId: String,
                    page: Int,
                    pageSize: Int,
                    params: MediaLibraryService.LibraryParams?
                ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
                    Futures.immediateFuture(
                        LibraryResult.ofItemList(ImmutableList.copyOf(children()), params)
                    )

                override fun onGetItem(
                    session: MediaLibrarySession,
                    browser: MediaSession.ControllerInfo,
                    mediaId: String
                ): ListenableFuture<LibraryResult<MediaItem>> {
                    val found = if (mediaId == ROOT_ID) {
                        rootItem()
                    } else {
                        children().firstOrNull { it.mediaId == mediaId }
                    }
                    return Futures.immediateFuture(
                        if (found != null) {
                            LibraryResult.ofItem(found, null)
                        } else {
                            LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
                        }
                    )
                }
            }
        )
            .setSessionActivity(pending)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val exo = player
        // Stop the service when nothing is playing; a real playback keeps the
        // foreground notification alive for screen-off audio.
        if (exo == null || !exo.playWhenReady || exo.mediaItemCount == 0) {
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        session?.release()
        session = null
        player = null
        super.onDestroy()
    }

    private fun children(): List<MediaItem> {
        val rows = runCatching {
            CwWidgetStore.read(applicationContext).rows
        }.getOrDefault(emptyList())
        return rows.map { row ->
            MediaItem.Builder()
                .setMediaId("cw:${row.parentType}:${row.parentId}")
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(row.showTitle)
                        .setSubtitle(row.episodeTitle ?: row.subtitle)
                        .setIsBrowsable(false)
                        .setIsPlayable(true)
                        .build()
                )
                .build()
        }
    }

    private fun rootItem(): MediaItem {
        val active = PlaybackEngineBridge.snapshot()
        return MediaItem.Builder()
            .setMediaId(ROOT_ID)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle("KBStream")
                    .setSubtitle(active.title.takeIf { it.isNotBlank() } ?: active.subtitle)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .build()
            )
            .build()
    }

    private companion object {
        const val ROOT_ID = "kbstream:root"
        const val REQUEST_ACTIVITY = 0x4D50
    }
}
