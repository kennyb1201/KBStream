package com.kennyb1201.kbstream.ui.player

import android.util.Log

/**
 * Raw JNI surface of `libdovi.so` + `libdovi_bridge.so` (built by
 * `scripts/build_dovi.sh`).
 *
 * Why this exists: [DolbyVisionCompat] identifies a Dolby Vision RPU by its NAL
 * header byte (type 62) and rewrites it by hand — the mapping/reshaping rewrite
 * that a Player 7 → 8.1 conversion needs. On this chipset the decoder stalls on
 * every variant of that rewrite (relabel, no-relabel, VPS rewrite), which is the
 * black screen with audio the DV settings exist to work around: the reference
 * player, handing the same file to libdovi and letting IT produce the 8.1 RPU,
 * renders. libdovi parses the RPU rather than pattern-matching it, so it is the
 * right author for those bytes and this is the way to it.
 *
 * Name-mangling is load-bearing, exactly as in [AssNative]: the C side is named
 * `Java_com_kennyb1201_kbstream_ui_player_DoviBridge_native*`, so the package,
 * the object name and each method name must not change without changing
 * `app/src/main/cpp/dovi_bridge.c` in the same commit — and the members stay at
 * Kotlin's default visibility, because an `internal` *function* is name-mangled
 * in the bytecode and would break that lookup.
 *
 * Nothing here may be called unless [available] is true: the JVM resolves an
 * `external fun` lazily, so an absent library raises UnsatisfiedLinkError at the
 * call site rather than at class load. Every caller in this app is written as
 * "use the bridge when [available], else the Kotlin path", which is the
 * fallback the DV settings already depend on for local builds and for any CI run
 * where the native step failed. (The `init { System.loadLibrary(...) }` a
 * conventional JNI object opens with would throw out of class initialization
 * instead, and there would be no fallback to take.)
 */
internal object DoviBridge {

    private const val TAG = "PLAYER_DV"

    /** Library name passed to [System.loadLibrary]. */
    const val LIBRARY = "dovi_bridge"

    /**
     * Whether this build actually carries libdovi. False on any build made
     * without running `scripts/build_dovi.sh` (including every local build and
     * any CI run where the native step failed), and what the RPU path checks
     * before it hands a sample to JNI.
     */
    val available: Boolean = runCatching { System.loadLibrary(LIBRARY) }
        .onFailure {
            Log.i(
                TAG,
                "dovi_bridge.so is not in this build: libdovi RPU conversion is unavailable and " +
                    "the Kotlin RPU rewrite handles the 8.1 path",
                it
            )
        }
        .isSuccess

    /**
     * Framing of the buffer handed to [nativeProcessVideoSample].
     *
     * `ANNEX_B` walks start codes, `LENGTH_DELIMITED` walks the big-endian NAL
     * lengths an MP4/fMP4 sample carries, and `SINGLE_NAL` is one NAL's own
     * bytes with neither — which is what the RPU conversion path has in hand
     * (see [convertRpuTo81]): the caller has already found the NAL.
     */
    const val NAL_FORMAT_ANNEX_B = 0
    const val NAL_FORMAT_LENGTH_DELIMITED = 1
    const val NAL_FORMAT_SINGLE_NAL = 2

    /** [nativeDetectProfile]: this NAL is not a valid Dolby Vision RPU. */
    const val NOT_DOLBY_VISION = -1

    /** [nativeDetectProfile] / [nativeProcessVideoSample]: the RPU would not parse. */
    const val PARSE_ERROR = -2

    /** [nativeProcessVideoSample]: the converted NAL does not fit in `outBuffer`. */
    const val BUFFER_TOO_SMALL = -3

    /**
     * libdovi's conversion modes, as the crate the build script pins reads them.
     *
     * Mode 2 is the universal converter the 8.1 path uses: the mapping curves
     * become no-ops and profiles 5, 7 and 8 are all handled, which is exactly
     * "8.1 for whatever this file claims to be". The mode numbers come from
     * libdovi's `ConversionMode`, and the two constants below it are pinned to
     * what 3.4.0 DOES rather than what its C API comments say: its `From<u8>`
     * maps 2 and 3 both to `To81` and 4 to `To84`, so the documented "3 = 8.4"
     * is not reachable and "4 = 8.1 preserving the mapping" is not either
     * (mode 4 is 8.4). Nothing in this app converts to 8.4 — a caller that ever
     * wants it must re-read that mapping against the pinned version first.
     */
    const val MODE_TO_81 = 2

    /** Kept for callers that deliberately ask for 8.4 (see the note above). */
    const val MODE_TO_84 = 4

    /**
     * The Dolby Vision profile of the RPU NAL at `payload[offset, offset+length)`,
     * or [NOT_DOLBY_VISION] / [PARSE_ERROR].
     *
     * The payload is the NAL as it sits in the stream from its two-byte NAL
     * header on (libdovi strips that header itself, and it recognizes it), with
     * no start code and no length field. `offset`/`length` select it inside
     * `payload` so a whole sample buffer can be handed over without a copy.
     */
    external fun nativeDetectProfile(payload: ByteArray, offset: Int, length: Int): Int

    /**
     * Processes one video sample (or, with [NAL_FORMAT_SINGLE_NAL], one NAL) and
     * returns the bytes written to `outBuffer`, or a negative error code.
     *
     * Handles the NAL scan for every framing, and per NAL:
     *
     *  - a valid UNSPEC62 Dolby Vision RPU: dropped when `stripDoviRpu`, else
     *    converted with `doviMode` when `convertDovi`, else forwarded untouched
     *    (a failed conversion forwards the original bytes rather than corrupting
     *    the stream);
     *  - an UNSPEC63 enhancement-layer NAL (or any NAL with a non-zero layer id):
     *    dropped when `stripDoviRpu` — a profile 7 single-layer output cannot
     *    carry the EL, and it is what stalls the decoder;
     *  - an HDR10+ (ST 2094-40) SEI NAL: dropped when `stripHdr10Plus`. This is
     *    the COARSE form — the whole SEI NAL goes, including any other message
     *    sharing it — where [DolbyVisionCompat] strips only the HDR10+ message
     *    and keeps the rest of the NAL. The extractor keeps its surgical version
     *    for that reason and passes false here; the flag exists so the sample
     *    path can strip a stream down in one call.
     *
     * `doviProfile` is the caller's expectation: 0 means "whatever the RPU
     * parses as", and a profile number means convert only when the parsed RPU is
     * that profile.
     */
    external fun nativeProcessVideoSample(
        sample: ByteArray,
        sampleLen: Int,
        nalFormat: Int,
        nalLengthFieldLength: Int,
        outBuffer: ByteArray,
        convertDovi: Boolean,
        doviMode: Int,
        doviProfile: Int,
        stripDoviRpu: Boolean,
        stripHdr10Plus: Boolean
    ): Int

    /**
     * The Profile 8.1 RPU payload for the UNSPEC62 NAL at `buf[header, nalEnd)`,
     * or null when this build has no libdovi, the NAL is not a convertible Dolby
     * Vision RPU, or the conversion failed.
     *
     * Payload only, and without the two-byte NAL header: that is the shape
     * [DolbyVisionCompat]'s in-place transforms write (`codeLen`, then the
     * original NAL header, then these bytes), and the shape its own
     * `rewriteRpuTo81` returns, so the two are drop-in alternatives for each
     * other at the call site.
     */
    fun convertRpuTo81(buf: ByteArray, header: Int, nalEnd: Int): ByteArray? {
        if (!available) return null
        val payloadLen = nalEnd - header
        if (payloadLen < 3) return null
        // The RPU NAL including its 2-byte header: libdovi's parser expects it
        // there and validates it.
        val input = buf.copyOfRange(header, nalEnd)
        // A conversion can grow the payload (mode 2 drops the mapping but
        // re-escapes the RBSP); the slack is generous because this is a few
        // KB per frame and the alternative is a sample silently left alone.
        val out = ByteArray(input.size * 2 + 128)
        val written = runCatching {
            nativeProcessVideoSample(
                sample = input,
                sampleLen = input.size,
                nalFormat = NAL_FORMAT_SINGLE_NAL,
                nalLengthFieldLength = 0,
                outBuffer = out,
                convertDovi = true,
                doviMode = MODE_TO_81,
                // Whatever the RPU says it is: mode 2 is the universal 8.1
                // converter, and a file that turned out to be 5 or 8 takes the
                // same path the spec's table gives it.
                doviProfile = 0,
                stripDoviRpu = false,
                stripHdr10Plus = false
            )
        }.getOrElse {
            Log.w(TAG, "libdovi could not convert an RPU; keeping the Kotlin rewrite", it)
            return null
        }
        // 0 means "nothing here to convert" and <0 is an error code, so both
        // leave the caller on its own rewrite. Fewer than 3 bytes cannot be a
        // NAL with a header and payload either.
        if (written < 3) return null
        // Drop the NAL header libdovi wrote back: the caller writes its own.
        val result = out.copyOfRange(2, written)
        // Profiling hook: the three per-RPU arrays this path allocates. Counted
        // so the allocator can be convicted before changing the copy path.
        com.kennyb1201.kbstream.data.reporting.PlaybackHeapTrace.noteDvRpuAllocation(
            input.size + out.size + result.size
        )
        return result
    }

    /**
     * Strips DV RPU/EL and/or HDR10+ SEI from one sample via libdovi.
     * Returns the stripped bytes, or null when this build has no libdovi
     * or the native call failed (caller falls back to the Kotlin stripper).
     *
     * Unlike [convertRpuTo81] this operates on a whole sample, not one NAL,
     * and writes into a caller-sized buffer.
     *
     * The sample is [buf]'s first [length] bytes: the JNI side reads the array
     * from 0, which is how [DolbyVisionCompat]'s in-place strip already has it.
     * Nothing here can grow — stripping only removes NALs — so the output buffer
     * is [length] bytes and the result is at most [length].
     *
     * Two things about the native strip a caller has to know, because they are
     * where it differs from the Kotlin parser it replaces:
     *
     *  - the enhancement layer goes with the RPU: `stripDoviRpu` drops UNSPEC63
     *    AND every NAL with a non-zero layer id, where the Kotlin strip knows
     *    only type 63. That is the P7 dual-layer case, and the reason the native
     *    strip is the thorough one.
     *  - its HDR10+ strip is coarse: the whole SEI NAL goes, where the Kotlin
     *    surgery keeps the NAL and removes only the ST 2094-40 message.
     */
    fun stripSample(
        buf: ByteArray,
        length: Int,
        nalFormat: Int,
        nalLengthFieldLength: Int,
        stripDv: Boolean,
        stripHdr10Plus: Boolean
    ): ByteArray? {
        if (!available) return null
        if (length <= 0) return null
        // Stripping only removes bytes; output cannot exceed input.
        val out = ByteArray(length)
        val written = stripSampleInto(
            buf, length, nalFormat, nalLengthFieldLength, stripDv, stripHdr10Plus, out
        )
        if (written < 0) return null
        return out.copyOf(written)
    }

    /**
     * [stripSample] into a caller-owned buffer: writes the stripped sample into
     * `out` and returns the number of bytes written, or -1 when this build has
     * no libdovi (or the native call failed) - which every caller reads as "run
     * the Kotlin stripper instead". No array is allocated.
     *
     * [DolbyVisionCompat]'s strip functions use this with a reusable per-thread
     * scratch, so a session never allocates a fresh output buffer per sample.
     * `out` must be at least [length] bytes; stripping only removes bytes, so
     * the result is at most [length].
     */
    fun stripSampleInto(
        buf: ByteArray,
        length: Int,
        nalFormat: Int,
        nalLengthFieldLength: Int,
        stripDv: Boolean,
        stripHdr10Plus: Boolean,
        out: ByteArray
    ): Int {
        if (!available) return -1
        if (length <= 0 || out.size < length) return -1
        val written = runCatching {
            nativeProcessVideoSample(
                sample = buf,
                sampleLen = length,
                nalFormat = nalFormat,
                nalLengthFieldLength = nalLengthFieldLength,
                outBuffer = out,
                convertDovi = false,
                doviMode = MODE_TO_81, // unused when convertDovi = false
                doviProfile = 0, // unused when convertDovi = false
                stripDoviRpu = stripDv,
                stripHdr10Plus = stripHdr10Plus
            )
        }.getOrElse {
            Log.w(TAG, "libdovi strip failed; keeping the Kotlin stripper", it)
            return -1
        }
        if (written < 0) {
            Log.w(TAG, "libdovi strip returned $written; keeping the Kotlin stripper")
            return -1
        }
        return written
    }

    /**
     * The RPU's Level 6 block — Dolby's ST 2086/HDR10 metadata fallback —
     * read out of the first UNSPEC62 NAL in a sample.
     *
     * Returns `[maxDisplayMasteringLuminance, minDisplayMasteringLuminance,
     * maxContentLightLevel, maxFrameAverageLightLevel]` in the RPU's own units,
     * or null when this build has no libdovi, the sample carries no RPU, or the
     * RPU carries no Level 6 block (the common answer for a stream whose HDR10
     * static metadata lives in the base layer's SEI instead).
     *
     * This is the one source of that metadata left once the RPU is stripped:
     * a Profile 8 base layer has no SEI of its own in plenty of remuxes, and
     * with the RPU gone nothing tells the display how to map the picture — see
     * [DvHdr10StaticInfo]. Never throws: a missing library or a failed parse is
     * "no metadata", exactly like the rest of this object.
     */
    fun readHdr10StaticMetadata(
        buf: ByteArray,
        length: Int,
        nalFormat: Int,
        nalLengthFieldLength: Int
    ): IntArray? {
        if (!available || length <= 0) return null
        val out = IntArray(4)
        val written = runCatching {
            nativeReadHdr10StaticMetadata(
                sample = buf,
                sampleLen = length,
                nalFormat = nalFormat,
                nalLengthFieldLength = nalLengthFieldLength,
                outValues = out
            )
        }.getOrElse {
            Log.w(TAG, "libdovi could not read the RPU's HDR10 metadata", it)
            return null
        }
        return if (written > 0) out else null
    }

    /**
     * [readHdr10StaticMetadata]'s JNI entry point. Writes the four Level 6
     * values into `outValues` and returns 1 when they were found, 0 when the
     * sample (or the RPU) carries none, or a negative error code.
     */
    external fun nativeReadHdr10StaticMetadata(
        sample: ByteArray,
        sampleLen: Int,
        nalFormat: Int,
        nalLengthFieldLength: Int,
        outValues: IntArray
    ): Int

    private val DV_PROFILE_REGEX = Regex("^(dvhe|dvav|dvh1|dva1)\\.(\\d+)\\.")

    /**
     * The Dolby Vision profile a track's codec string declares — 5, 7 or 8 — or
     * [NOT_DOLBY_VISION] when it declares none.
     *
     * Pure string work on purpose: it is asked on the format path (every format
     * change of a DV track) and answers the only question the JNI side would
     * otherwise be needed for there, `dvhe.07` being profile 7. An unknown
     * profile number reads as [NOT_DOLBY_VISION] rather than a guess.
     */
    fun detectDvProfile(codecString: String?): Int {
        val match = codecString?.let { DV_PROFILE_REGEX.find(it.trim()) } ?: return NOT_DOLBY_VISION
        return match.groupValues[2].toIntOrNull() ?: NOT_DOLBY_VISION
    }
}
