package com.kennyb1201.kbstream.data.player

/**
 * One source of truth for the aspect-mode index shared by every playback
 * surface (ExoPlayer's PlayerView, the P5 GLES renderer and libmpv).
 *
 * The index is the UI's mode list, never a Media3 resize constant: the two
 * enums happen to contain 3 and 4, which is why comparing them directly once
 * made Zoom pin 4:3 and Fill pin 16:9. [resizeBase] is the only bridge from an
 * index to a base resize mode; [forcedAspect] is the only place a forced ratio
 * is decided.
 */
object AspectRatioRules {

    const val MODE_FIT = 0
    const val MODE_ZOOM = 1
    const val MODE_FILL = 2
    const val MODE_FORCE_16_9 = 3
    const val MODE_FORCE_4_3 = 4

    const val MODE_COUNT = 5
    const val MODE_FOLLOW_GLOBAL = -1

    const val ASPECT_16_9 = 16f / 9f
    const val ASPECT_4_3 = 4f / 3f

    enum class ResizeBase { FIT, ZOOM, FILL, FORCED }

    /** Scale of the fullscreen quad for one aspect mode. */
    data class QuadScale(val scaleX: Float, val scaleY: Float)

    /** libmpv properties for one aspect mode, so both engines apply one rule. */
    data class MpvAspectSettings(
        val keepAspect: Boolean,
        val panscan: Double,
        val videoAspectOverride: String
    )

    /** Clamps any caller-supplied mode index to the valid UI range. */
    fun clamp(index: Int): Int = index.coerceIn(MODE_FIT, MODE_FORCE_4_3)

    /**
     * Clamps a stored per-title value. The negative sentinel means
     * "follow the global default" and is preserved; any other out-of-range
     * number becomes a valid mode instead of being applied raw.
     */
    fun clampStoredOverride(index: Int): Int =
        if (index < MODE_FIT) MODE_FOLLOW_GLOBAL else clamp(index)

    /** The pinned ratio for a forced mode, or null when the stream decides. */
    fun forcedAspect(index: Int): Float? = when (clamp(index)) {
        MODE_FORCE_16_9 -> ASPECT_16_9
        MODE_FORCE_4_3 -> ASPECT_4_3
        else -> null
    }

    /** The base resize behavior. Forced modes pin a ratio on top of FIT. */
    fun resizeBase(index: Int): ResizeBase = when (clamp(index)) {
        MODE_ZOOM -> ResizeBase.ZOOM
        MODE_FILL -> ResizeBase.FILL
        MODE_FORCE_16_9, MODE_FORCE_4_3 -> ResizeBase.FORCED
        else -> ResizeBase.FIT
    }

    /** True shape of a coded frame after its pixel aspect ratio is applied. */
    fun unpinnedAspect(width: Int, height: Int, pixelWidthHeightRatio: Float): Float {
        if (width <= 0 || height <= 0) return 0f
        val par =
            if (pixelWidthHeightRatio.isFinite() && pixelWidthHeightRatio > 0f) {
                pixelWidthHeightRatio
            } else {
                1f
            }
        return width.toFloat() * par / height.toFloat()
    }

    /**
     * Quad scale in normalized viewport space for a video aspect (already
     * PAR-corrected, except when a forced mode replaces it).
     *
     * Fit and forced modes letterbox/pillarbox to fit; Zoom covers and crops;
     * Fill stretches. The result matches libmpv's keepaspect/panscan rules.
     */
    fun quadScale(videoAspect: Float, viewAspect: Float, aspectIndex: Int): QuadScale {
        if (!videoAspect.isFinite() || videoAspect <= 0f ||
            !viewAspect.isFinite() || viewAspect <= 0f
        ) {
            return QuadScale(1f, 1f)
        }
        val target = forcedAspect(aspectIndex) ?: videoAspect
        return when (resizeBase(aspectIndex)) {
            ResizeBase.FILL -> QuadScale(1f, 1f)
            ResizeBase.FIT -> contain(target, viewAspect)
            ResizeBase.ZOOM -> cover(target, viewAspect)
            ResizeBase.FORCED -> contain(target, viewAspect)
        }
    }

    /** The same rule from coded dimensions plus PAR and viewport dimensions. */
    fun quadScale(
        videoWidth: Int,
        videoHeight: Int,
        pixelWidthHeightRatio: Float,
        viewWidth: Int,
        viewHeight: Int,
        aspectIndex: Int
    ): QuadScale {
        if (videoWidth <= 0 || videoHeight <= 0 || viewWidth <= 0 || viewHeight <= 0) {
            return QuadScale(1f, 1f)
        }
        val videoAspect = unpinnedAspect(videoWidth, videoHeight, pixelWidthHeightRatio)
        val viewAspect = viewWidth.toFloat() / viewHeight.toFloat()
        return quadScale(videoAspect, viewAspect, aspectIndex)
    }

    /** mpv property values for one aspect mode. */
    fun mpvSettings(index: Int): MpvAspectSettings = when (clamp(index)) {
        MODE_ZOOM -> MpvAspectSettings(
            keepAspect = true,
            panscan = 1.0,
            videoAspectOverride = "no"
        )
        MODE_FILL -> MpvAspectSettings(
            keepAspect = false,
            panscan = 0.0,
            videoAspectOverride = "no"
        )
        MODE_FORCE_16_9 -> MpvAspectSettings(
            keepAspect = true,
            panscan = 0.0,
            videoAspectOverride = "16:9"
        )
        MODE_FORCE_4_3 -> MpvAspectSettings(
            keepAspect = true,
            panscan = 0.0,
            videoAspectOverride = "4:3"
        )
        else -> MpvAspectSettings(
            keepAspect = true,
            panscan = 0.0,
            videoAspectOverride = "no"
        )
    }

    private fun contain(videoAspect: Float, viewAspect: Float): QuadScale =
        if (videoAspect > viewAspect) {
            QuadScale(1f, viewAspect / videoAspect)
        } else {
            QuadScale(videoAspect / viewAspect, 1f)
        }

    private fun cover(videoAspect: Float, viewAspect: Float): QuadScale =
        if (videoAspect > viewAspect) {
            QuadScale(videoAspect / viewAspect, 1f)
        } else {
            QuadScale(1f, viewAspect / videoAspect)
        }
}
