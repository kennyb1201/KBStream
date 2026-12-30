package com.kennyb1201.kbstream.ui.player

import android.content.Context
import com.kennyb1201.kbstream.R

/**
 * Batch C2: localizes the INFO panel's row labels for DISPLAY only.
 *
 * The pure formatters ([PlayerInfoStats], [MpvInfoLines]) and every diagnostics
 * paste stay English on purpose: a field report or a side-by-side compare is
 * written in one language, and unit tests pin those exact strings. This object
 * is applied by the two activities after a block is formatted, replacing only
 * the known label before a colon (and inside ` • ` segments) with the locale's
 * word. Unknown labels and all values pass through unchanged.
 */
internal object PlayerInfoUi {

    fun localizeBlock(context: Context, block: String): String =
        localizeBlock(block) { label ->
            LABEL_RES[label]?.let { context.getString(it) }
        }

    fun localizeBlock(block: String, label: (String) -> String?): String {
        if (block.isEmpty()) return block
        return block.lineSequence().joinToString("\n") { line ->
            line.split(" • ").joinToString(" • ") { part ->
                val sep = part.indexOf(": ")
                if (sep <= 0) return@joinToString part
                val head = part.substring(0, sep)
                val localized = label(head) ?: return@joinToString part
                localized + part.substring(sep)
            }
        }
    }

    private val LABEL_RES: Map<String, Int> = mapOf(
        "Resolution" to R.string.player_info_label_resolution,
        "Codec" to R.string.player_info_label_codec,
        "Bitrate" to R.string.player_info_label_bitrate,
        "Decoder" to R.string.player_info_label_decoder,
        "Pixel ratio" to R.string.player_info_label_pixel_ratio,
        "HDR" to R.string.player_info_label_hdr,
        "Language" to R.string.player_info_label_language,
        "Channels" to R.string.player_info_label_channels,
        "Sample rate" to R.string.player_info_label_sample_rate,
        "Throughput" to R.string.player_info_label_throughput,
        "Buffer" to R.string.player_info_label_buffer,
        "Buffered" to R.string.player_info_label_buffered,
        "Rebuffers" to R.string.player_info_label_rebuffers,
        "Frame rate" to R.string.player_info_label_frame_rate,
        "A/V offset" to R.string.player_info_label_av_offset,
        "A/V sync" to R.string.player_info_label_av_sync,
        "Dropped frames" to R.string.player_info_label_dropped_frames,
        "Speed" to R.string.player_info_label_speed,
        "Display" to R.string.player_info_label_display,
        "AFR" to R.string.player_info_label_afr,
        "Display HDR" to R.string.player_info_label_display_hdr,
        "Host" to R.string.player_info_label_host,
        "Fetch lanes" to R.string.player_info_label_fetch_lanes,
        "Receive window" to R.string.player_info_label_receive_window,
        "Device" to R.string.player_info_label_device,
        "File" to R.string.player_info_label_file,
        "Output" to R.string.player_info_label_output,
        "Audio output" to R.string.player_info_label_output,
        "Pixel format" to R.string.player_info_label_pixel_format,
        "Matrix" to R.string.player_info_label_matrix,
        "Subtitle" to R.string.player_info_label_subtitle,
        "Source" to R.string.player_info_label_source,
        "Engine" to R.string.player_info_label_engine,
        "Tuning" to R.string.player_info_label_tuning,
        "Drawn by" to R.string.player_info_label_drawn_by,
        "Format" to R.string.player_info_label_format,
        "Offset" to R.string.player_info_label_offset
    )
}
