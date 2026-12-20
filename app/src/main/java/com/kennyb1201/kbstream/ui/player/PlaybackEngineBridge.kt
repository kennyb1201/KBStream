package com.kennyb1201.kbstream.ui.player

import android.content.Context
import androidx.media3.common.Player

/**
 * Single active-engine source for the media session surface (Batch MediaSession
 * remainders). Native publishes its real Media3 [Player] and transport here;
 * MPV publishes metadata + transport callbacks through [MpvMediaSession].
 *
 * Fence (named remainder for Kenny): MPV transport parity cannot bind directly
 * to Media3's MediaLibrarySession yet because the MPV surface is the classic
 * `MPVLib` view (`MpvPlayerActivity.setupMediaSession()` builds
 * [MpvMediaSession] over `MPVLib` callbacks instead of exposing a Media3
 * [Player], and this app's mpv-android AAR has no Player adapter). This batch
 * removes the service's private ExoPlayer, feeds Native through this bridge, and
 * keeps MPV metadata/transport visible through the bridge as the named MPV gap.
 */
internal object PlaybackEngineBridge {

    enum class Engine { NONE, NATIVE, MPV }

    data class Snapshot(
        val engine: Engine = Engine.NONE,
        val title: String = "",
        val subtitle: String = "",
        val mediaId: String = "",
        val playing: Boolean = false
    )

    @Volatile private var nativePlayer: Player? = null
    @Volatile private var engine: Engine = Engine.NONE
    @Volatile private var mpvTitle: String = ""
    @Volatile private var mpvSubtitle: String = ""
    @Volatile private var mpvPlaying: Boolean = false

    fun attachNative(player: Player) {
        nativePlayer = player
        engine = Engine.NATIVE
    }

    fun attachMpv(title: String, subtitle: String) {
        mpvTitle = title
        mpvSubtitle = subtitle
        engine = Engine.MPV
    }

    fun updateMpv(title: String, subtitle: String, playing: Boolean) {
        mpvTitle = title
        mpvSubtitle = subtitle
        mpvPlaying = playing
    }

    fun clear(target: Engine) {
        if (engine != target) return
        if (target == Engine.NATIVE) nativePlayer = null
        engine = Engine.NONE
    }

    fun snapshot(): Snapshot = when (engine) {
        Engine.NATIVE -> {
            val player = nativePlayer
            val meta = player?.currentMediaItem?.mediaMetadata
            Snapshot(
                engine = Engine.NATIVE,
                title = meta?.title?.toString().orEmpty(),
                subtitle = meta?.subtitle?.toString().orEmpty(),
                mediaId = player?.currentMediaItem?.mediaId.orEmpty(),
                playing = player?.isPlaying == true
            )
        }
        Engine.MPV -> Snapshot(
            engine = Engine.MPV,
            title = mpvTitle,
            subtitle = mpvSubtitle,
            playing = mpvPlaying
        )
        Engine.NONE -> Snapshot()
    }

    /** Native owns transport; MPV parity is the named remainder above. */
    fun play(): Boolean {
        val player = nativePlayer ?: return false
        player.play()
        return true
    }

    fun pause(): Boolean {
        val player = nativePlayer ?: return false
        player.pause()
        return true
    }

    fun seekTo(positionMs: Long): Boolean {
        val player = nativePlayer ?: return false
        player.seekTo(positionMs)
        return true
    }

    fun sessionPlayer(context: Context): Player = PlaybackSessionPlayerFactory.create(context)
}
