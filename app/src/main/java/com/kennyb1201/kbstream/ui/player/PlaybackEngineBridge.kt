package com.kennyb1201.kbstream.ui.player

import androidx.media3.common.Player

/**
 * Single active-engine source for the media session surface (Batch MediaSession
 * substance): Native and MPV both publish snapshot + transport through one
 * binding. PlaybackLibraryService binds its MediaLibrarySession to the active
 * Native player; it never creates a private ExoPlayer.
 */
internal object PlaybackEngineBridge {

    enum class Engine { NONE, NATIVE, MPV }

    data class Snapshot(
        val engine: Engine = Engine.NONE,
        val title: String = "",
        val subtitle: String = "",
        val mediaId: String = "",
        val playing: Boolean = false,
        val positionMs: Long = 0L
    )

    internal interface Binding {
        val engine: Engine
        fun snapshot(): Snapshot
        fun play(): Boolean
        fun pause(): Boolean
        fun seekTo(positionMs: Long): Boolean
        fun stop(): Boolean
    }

    @Volatile private var binding: Binding? = null

    val activeEngine: Engine get() = binding?.engine ?: Engine.NONE

    fun activePlayer(): Player? =
        (binding as? NativeBinding)?.player

    fun attachNative(player: Player) {
        binding = NativeBinding(player)
    }

    fun attachMpv(
        title: String,
        subtitle: String,
        playing: Boolean = false,
        positionMs: Long = 0L,
        onPlay: () -> Unit = {},
        onPause: () -> Unit = {},
        onSeek: (Long) -> Unit = {},
        onStop: () -> Unit = {}
    ) {
        binding = MpvBinding(
            title = title,
            subtitle = subtitle,
            onPlay = onPlay,
            onPause = onPause,
            onSeek = onSeek,
            onStop = onStop,
            now = { Snapshot(Engine.MPV, title, subtitle, "", playing, positionMs) }
        )
    }

    fun updateMpv(
        title: String,
        subtitle: String,
        playing: Boolean,
        positionMs: Long = 0L
    ) {
        val current = binding as? MpvBinding ?: return
        binding = MpvBinding(
            title = title,
            subtitle = subtitle,
            onPlay = current.onPlay,
            onPause = current.onPause,
            onSeek = current.onSeek,
            onStop = current.onStop,
            now = { Snapshot(Engine.MPV, title, subtitle, "", playing, positionMs) }
        )
    }

    fun clear(target: Engine) {
        if (activeEngine == target) binding = null
    }

    fun snapshot(): Snapshot = binding?.snapshot() ?: Snapshot()

    fun play(): Boolean = binding?.play() ?: false

    fun pause(): Boolean = binding?.pause() ?: false

    fun seekTo(positionMs: Long): Boolean = binding?.seekTo(positionMs) ?: false

    fun stop(): Boolean = binding?.stop() ?: false

    /** Test seam for fake Native/MPV engine bindings. */
    internal fun install(binding: Binding?) {
        this.binding = binding
    }

    private class NativeBinding(val player: Player) : Binding {
        override val engine = Engine.NATIVE

        override fun snapshot(): Snapshot {
            val meta = player.currentMediaItem?.mediaMetadata
            return Snapshot(
                engine = Engine.NATIVE,
                title = meta?.title?.toString().orEmpty(),
                subtitle = meta?.subtitle?.toString().orEmpty(),
                mediaId = player.currentMediaItem?.mediaId.orEmpty(),
                playing = player.isPlaying,
                positionMs = player.currentPosition
            )
        }

        override fun play(): Boolean {
            player.play()
            return true
        }

        override fun pause(): Boolean {
            player.pause()
            return true
        }

        override fun seekTo(positionMs: Long): Boolean {
            player.seekTo(positionMs)
            return true
        }

        override fun stop(): Boolean {
            player.stop()
            return true
        }
    }

    private class MpvBinding(
        val title: String,
        val subtitle: String,
        val onPlay: () -> Unit,
        val onPause: () -> Unit,
        val onSeek: (Long) -> Unit,
        val onStop: () -> Unit,
        val now: () -> Snapshot
    ) : Binding {
        override val engine = Engine.MPV
        override fun snapshot(): Snapshot = now()
        override fun play(): Boolean {
            onPlay()
            return true
        }
        override fun pause(): Boolean {
            onPause()
            return true
        }
        override fun seekTo(positionMs: Long): Boolean {
            onSeek(positionMs)
            return true
        }
        override fun stop(): Boolean {
            onStop()
            return true
        }
    }
}
