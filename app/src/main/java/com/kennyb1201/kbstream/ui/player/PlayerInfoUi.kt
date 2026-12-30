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

    fun localizeBlock(context: Context, block: String): String {
        val labeled = localizeBlock(block) { label ->
            LABEL_RES[label]?.let { context.getString(it) }
        }
        return labeled.lineSequence().joinToString("\n") { line ->
            localizeNightProof(context, line)
        }
    }

    /** Batch H4: the INFO proof line localizes its labels; the paste stays English. */
    private fun localizeNightProof(context: Context, line: String): String {
        val match = NIGHT_PROOF.matchEntire(line) ?: return line
        val state = match.groupValues[1]
        val strength = when (match.groupValues[2]) {
            "Gentle" -> context.getString(R.string.settings_night_strength_gentle)
            "Strong" -> context.getString(R.string.settings_night_strength_strong)
            else -> context.getString(R.string.settings_night_strength_standard)
        }
        val path = localizeNightPath(context, match.groupValues[3])
        return context.getString(R.string.player_info_label_night) + ": " +
            context.getString(
                if (state == "on") R.string.player_info_night_on else R.string.player_info_night_off
            ) + " \u00b7 " +
            context.getString(R.string.settings_night_strength) + " " + strength + " \u00b7 " + path
    }

    private fun localizeNightPath(context: Context, raw: String): String {
        if (raw == "off") return context.getString(R.string.player_info_night_off)
        if (raw == "Exo compressor engaged") {
            return context.getString(R.string.player_info_night_engaged_exo)
        }
        if (raw == "MPV dynaudnorm engaged") {
            return context.getString(R.string.player_info_night_engaged_mpv)
        }
        val bypass = BYPASS_PROOF.matchEntire(raw) ?: return raw
        val format = if (bypass.groupValues[1] == "bypassed-passthrough") {
            R.string.player_info_night_bypassed_passthrough
        } else {
            R.string.player_info_night_bypassed_external
        }
        return context.getString(format, localizeNightReason(context, bypass.groupValues[2]))
    }

    private fun localizeNightReason(context: Context, raw: String): String {
        val res = when (raw) {
            "explicit Passthrough" -> R.string.player_info_night_reason_explicit_passthrough
            "passthrough path" -> R.string.player_info_night_reason_passthrough_path
            "external player" -> R.string.player_info_night_reason_external_player
            "cast" -> R.string.player_info_night_reason_cast
            "decode pending next channel" -> R.string.player_info_night_reason_decode_pending
            else -> return raw
        }
        return context.getString(res)
    }

    private val NIGHT_PROOF = Regex(
        "^Night: (on|off) · Strength (Gentle|Standard|Strong) · (.*)$"
    )
    private val BYPASS_PROOF = Regex("^(bypassed-passthrough|bypassed-external) \\((.*)\\)$")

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
