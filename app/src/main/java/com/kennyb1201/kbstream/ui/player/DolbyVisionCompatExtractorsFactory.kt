package com.kennyb1201.kbstream.ui.player

import android.net.Uri
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import java.io.EOFException

/**
 * Wraps the stock Media3 [ExtractorsFactory] and, for video tracks, intercepts
 * the sample stream to strip Dolby Vision Profile 7 RPU / enhancement-layer NAL
 * units on the fly (see [DolbyVisionCompat]). Non-DV content is a strict
 * pass-through that never touches the buffering path.
 *
 * Framing per container:
 *  - Media3's MP4 / fragmented MP4 extractors convert length-prefixed HEVC NAL
 *    units to Annex-B start codes before calling TrackOutput, so their samples
 *    are handled as Annex-B here too.
 *  - TS and Matroska reach TrackOutput as Annex-B as well. This single framing
 *    path covers MP4, fMP4, TS and the common single-track MKV remuxes where
 *    the DV RPU rides in-band.
 *
 * Detection happens in two stages. Tracks whose codec string declares Dolby
 * Vision (dvhe/dvh1 via a dvcc box) strip immediately and have their codec
 * rewritten so Media3 never queries a Dolby Vision decoder — but only when
 * [dvRewriteEnabled] is set (DV mode "P7 → 8.1" or "Strip All"). In the
 * "P7 → 8.1" mode only Profile 7 qualifies (every other DV profile is passed
 * through so DV displays get the real thing); with [convertAllProfiles] set
 * ("Strip All") every profile
 * — 4/5/7/8 — is converted for displays without Dolby Vision. On devices with
 * a native Dolby Vision decoder ([nativeDvSupported]) the HDR10-base profiles
 * (4/8) pass through as real Dolby Vision — which those devices decode
 * natively (mutating them is what makes MTK-class HEVC decoders stall with
 * zero output frames) — EXCEPT in the explicit "Strip All" mode, where the
 * user has told us the display has no Dolby Vision at all and P4/P8 are
 * always stripped to HDR10 even on DV-capable devices (a DV decoder on the
 * box does not mean the TV can show DV; on such combos the platform DV
 * pipeline black-screens the non-DV display, so Strip All must win). Profiles 4/8
 * already carry a standard HDR10 base layer, so on non-DV devices they are
 * re-advertised as hvc1,
 * their VPS is rewritten to a clean single-layer parameter set (a DV VPS left
 * behind after the strip makes some decoders stall waiting for RPUs), and only
 * the DV RPU / EL and (per toggle) HDR10+ SEI NALs are dropped — every other
 * byte stays bit-exact; P5 has no HDR10 base, so it stays a best-effort
 * plain-HEVC fallback that the GLES shader / FFmpeg path color-corrects. Tracks reported as
 * plain HEVC (hvc1/hev1 — muxers that omitted the dvcc marker) are sniffed
 * over the first samples: in-band RPU NALs engage the same strip (DV remuxes,
 * when DV conversion is enabled), and with [stripHdr10Plus] set, ST 2094-40
 * SEIs are removed from plain-HDR10+ releases so HDR10+-intolerant TVs don't
 * black-screen. With DV conversion disabled but the HDR10+ strip on (DV mode
 * Off + toggle), only the HDR10+ SEIs are removed and DV streams are never
 * touched. DV→HDR10 conversions themselves (Strip All) always drop
 * HDR10+ SEI NALs from the samples regardless of the toggle — the converted
 * stream is static HDR10, and HDR10+ dynamic metadata black-screens the same
 * HDR10+-intolerant TVs these modes exist for (common on P8 WEB-DL encodes
 * that carry DV + HDR10+ in one track). Media3 1.9 has no Format-level HDR10+
 * passthrough, so the sample-level strip is the whole story. Verified-clean
 * samples are forwarded untouched, so a false negative only ever costs a few
 * buffered samples, never picture data.
 *
 * MKV variants where the RPU only exists as BlockAdditional side data are not
 * reachable here (stock Media3 discards that data before TrackOutput); on those
 * files the base layer already reaches the decoder clean and the codec rewrite
 * above is what fixes playback.
 */
/**
 * How a declared single-layer Dolby Vision profile with an HDR10 base layer
 * (P4 / P8) is handled once the mode has decided to rewrite it.
 *
 * Extracted as a pure value so the whole matrix is pinned by a unit test
 * without a player: the four paths are materially different, and the wrong one
 * black-screens a non-DV TV (native passthrough), stalls an MTK-class decoder
 * (strip), or fixes playback (relabel-only, and the keep-DV strip).
 */
internal enum class Hdr10BaseHandling { PASSTHROUGH, RELABEL_ONLY, STRIP_RPU_KEEP_DV, STRIP }

/**
 * The P4/P8 handling for one stream.
 *
 *  - [Hdr10BaseHandling.PASSTHROUGH]: a DV-capable box on a DV-capable display
 *    in Auto (or any mode that is not the explicit "Strip All") — the platform
 *    DV pipeline shows the real thing.
 *  - [Hdr10BaseHandling.RELABEL_ONLY]: a DV-capable box on a NON-DV display in
 *    Auto. The platform pipeline black-screens the sink, and rewriting the
 *    VPS/SPS is what stalls MTK-class decoders, so the base layer is
 *    re-advertised as plain HEVC, the codec config's VPS is rewritten to a
 *    clean single-layer set, and the DV RPU/EL and the HDR10+ SEI are removed
 *    in place — no SPS/PPS and no in-sample parameter set is touched (see
 *    `Mode.STRIP_NALS_ONLY`).
 *  - [Hdr10BaseHandling.STRIP_RPU_KEEP_DV]: the explicit "Strip All" override
 *    on a box with a DV decoder driving a display that does NOT support Dolby
 *    Vision — the Nuvio-style strip, which keeps the track declared as Dolby
 *    Vision (so the box's DV decoder takes it, and emits HDR10 once the RPU is
 *    gone) and removes only the RPU/EL NALs. See [Hdr10BaseHandling].
 *  - [Hdr10BaseHandling.STRIP]: no DV decoder on the box, or the explicit
 *    "Strip All" override — strip the RPU/EL/HDR10+ NALs to HDR10 as before.
 */
internal fun selectHdr10BaseHandling(
    nativeDvSupported: Boolean,
    nonDvDisplayOnDvDevice: Boolean,
    convertAllProfiles: Boolean,
    /**
     * The display's own Dolby Vision capability, as the CALL SITE resolved it —
     * distinct from [nonDvDisplayOnDvDevice], which is an AUTO-mode fact (a DV
     * decoder on a non-DV display in AUTO, and false in every explicit mode,
     * "Strip All" included).
     *
     * Null means "the caller did not supply it", and then the mode-3 keep-DV
     * arm is never taken: the box is not allowed to infer a non-DV display from
     * the absence of an AUTO-mode flag it deliberately withholds in mode 3.
     * [displaySupportsDv] has to be `false` to arm it — an unknown display is
     * not a non-DV display, because the failure this arm risks on a DV display
     * (Dolby Vision stripped and handed to a DV sink) is worse than the stall
     * it fixes on a non-DV one.
     */
    displaySupportsDv: Boolean? = null,
): Hdr10BaseHandling = when {
    nativeDvSupported && !convertAllProfiles -> Hdr10BaseHandling.PASSTHROUGH
    nonDvDisplayOnDvDevice && !convertAllProfiles -> Hdr10BaseHandling.RELABEL_ONLY
    // Mode 3 ("Strip All") on a DV decoder driving a NON-DV display: the
    // reference player's "Always Strip DV" shape, which plays this box where
    // every relabel-and-rewrite variant is field-dead (configure OK, zero
    // output on OMX.MTK.VIDEO.DECODER.HEVC). Only mode 3 takes it - Auto's
    // non-DV-display combination stays on the relabel, and a DV-capable display
    // keeps the relabel too, because "Strip All" there is a user asking for
    // HDR10 rather than a sink that cannot show Dolby Vision.
    convertAllProfiles && nativeDvSupported && displaySupportsDv == false ->
        Hdr10BaseHandling.STRIP_RPU_KEEP_DV
    else -> Hdr10BaseHandling.STRIP
}

internal class DolbyVisionCompatExtractorsFactory(
    private val delegate: ExtractorsFactory,
    private val stripHdr10Plus: Boolean = false,
    private val convertAllProfiles: Boolean = false,
    private val dvRewriteEnabled: Boolean = true,
    private val convertP7To81: Boolean = false,
    private val convertP5To81: Boolean = false,
    private val nativeDvSupported: Boolean = false,
    /**
     * A DV-capable box driving a NON-DV display in Auto. Native passthrough
     * black-screens such a sink, and a bitstream-mutating strip is what stalls
     * MTK-class decoders, so P4/P8 take the relabel-only path instead (see
     * [selectHdr10BaseHandling]).
     */
    private val nonDvDisplayOnDvDevice: Boolean = false,
    /**
     * Whether the attached display itself supports Dolby Vision, as the call
     * site resolved it — a plain capability read, true or false in EVERY mode
     * (unlike [nonDvDisplayOnDvDevice], which is an AUTO-only combination).
     *
     * Null is "not supplied": the caller did not tell the factory, so the
     * mode-3 keep-DV arm can never be taken on an assumption — see
     * [selectHdr10BaseHandling].
     */
    private val displaySupportsDv: Boolean? = null,
    /**
     * The Dolby Vision profile the in-band sniff read out of the first RPU, when
     * the container itself declared none (F3, spec 2026-11-27).
     *
     * The one thing this file cannot do for a remux is engage the player's GPU
     * colour path, and that is what a sniffed P5 needs: a track declared `hvc1`
     * never reaches the platform's Dolby Vision pipeline, so it is stripped to
     * plain HEVC here whatever the box can do natively — and stripped ICtCp with
     * no conversion is the same green picture. The player turns this into one
     * bounded rebuild with the raw-plane renderer in place, exactly as it already
     * does for a declared P5 (see `p5ReroutePending`).
     *
     * Called once per sniffed profile, on the extractor's thread.
     */
    private val onSniffedDvProfile: ((Int) -> Unit)? = null
) : ExtractorsFactory {

    override fun createExtractors(): Array<Extractor> {
        Log.i("PLAYER_DV", "Compat extractor factory invoked (default)")
        return delegate.createExtractors().map { wrap(it) }.toTypedArray()
    }

    override fun createExtractors(
        uri: Uri,
        responseHeaders: Map<String, List<String>>
    ): Array<Extractor> {
        Log.i(
            "PLAYER_DV",
            "Compat extractor factory invoked uri=${uri.lastPathSegment ?: uri} " +
                "headers=${responseHeaders.keys.joinToString(",")}"
        )
        return delegate.createExtractors(uri, responseHeaders).map { wrap(it) }.toTypedArray()
    }

    private fun wrap(extractor: Extractor): Extractor {
        val name = extractor.javaClass.name
        val simpleName = name.substringAfterLast('.')
        // Keep the wrapper in front of every candidate returned by
        // DefaultExtractorsFactory. Media3 may return a container-specific
        // extractor whose implementation is decorated/proxied, so relying
        // only on the concrete class name can silently bypass DV rewriting.
        // VideoCompatExtractor only intercepts video tracks; audio and other
        // track types remain direct pass-throughs. Media3 emits the HEVC
        // access units seen here as Annex-B for the progressive containers
        // handled by this factory.
        val framing = NalFraming.ANNEX_B
        Log.i(
            "PLAYER_DV",
            "Wrapping extractor=$simpleName framing=$framing " +
                "allProfiles=$convertAllProfiles rewriteEnabled=$dvRewriteEnabled " +
                "stripHdr10Plus=$stripHdr10Plus convertP7To81=$convertP7To81 convertP5To81=$convertP5To81 " +
                "nativeDv=$nativeDvSupported nonDvDisplay=$nonDvDisplayOnDvDevice " +
                "displaySupportsDv=$displaySupportsDv"
        )
        return VideoCompatExtractor(
            extractor, framing, stripHdr10Plus, convertAllProfiles, dvRewriteEnabled,
            convertP7To81, convertP5To81, nativeDvSupported, nonDvDisplayOnDvDevice,
            displaySupportsDv, onSniffedDvProfile
        )
    }
}

/** How HEVC NAL units are framed in the sample stream for a given container. */
internal enum class NalFraming { ANNEX_B, LENGTH_DELIMITED }

/** Forwards to a delegate extractor but routes video tracks through a stripping TrackOutput. */
private class VideoCompatExtractor(
    private val delegate: Extractor,
    private val framing: NalFraming,
    private val stripHdr10Plus: Boolean,
    private val convertAllProfiles: Boolean,
    private val dvRewriteEnabled: Boolean,
    private val convertP7To81: Boolean,
    private val convertP5To81: Boolean,
    private val nativeDvSupported: Boolean,
    private val nonDvDisplayOnDvDevice: Boolean,
    private val displaySupportsDv: Boolean?,
    private val onSniffedDvProfile: ((Int) -> Unit)?
) : Extractor {

    override fun init(output: ExtractorOutput) {
        Log.i("PLAYER_DV", "Compat extractor initialized=${delegate.javaClass.simpleName}")
        delegate.init(
            VideoCompatExtractorOutput(
                output, framing, stripHdr10Plus, convertAllProfiles, dvRewriteEnabled,
                convertP7To81, convertP5To81, nativeDvSupported, nonDvDisplayOnDvDevice,
                displaySupportsDv, onSniffedDvProfile
            )
        )
    }

    override fun sniff(input: ExtractorInput): Boolean = delegate.sniff(input)

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int =
        delegate.read(input, seekPosition)

    override fun seek(position: Long, timeUs: Long) = delegate.seek(position, timeUs)

    override fun release() = delegate.release()

    override fun getUnderlyingImplementation(): Extractor = delegate.underlyingImplementation
}

private class VideoCompatExtractorOutput(
    private val delegate: ExtractorOutput,
    private val framing: NalFraming,
    private val stripHdr10Plus: Boolean,
    private val convertAllProfiles: Boolean,
    private val dvRewriteEnabled: Boolean,
    private val convertP7To81: Boolean,
    private val convertP5To81: Boolean,
    private val nativeDvSupported: Boolean,
    private val nonDvDisplayOnDvDevice: Boolean,
    private val displaySupportsDv: Boolean?,
    private val onSniffedDvProfile: ((Int) -> Unit)?
) : ExtractorOutput {

    override fun track(id: Int, type: Int): TrackOutput {
        val track = delegate.track(id, type)
        return if (type == C.TRACK_TYPE_VIDEO) {
            VideoCompatTrackOutput(
                track, framing, stripHdr10Plus, convertAllProfiles, dvRewriteEnabled,
                convertP7To81, convertP5To81, nativeDvSupported, nonDvDisplayOnDvDevice,
                displaySupportsDv, onSniffedDvProfile
            )
        } else {
            track
        }
    }

    override fun endTracks() = delegate.endTracks()

    override fun seekMap(seekMap: SeekMap) = delegate.seekMap(seekMap)
}

/**
 * TrackOutput that buffers each video sample while active and either passes it
 * through untouched, sniffs it for in-band Dolby Vision RPU NALs, or strips
 * them (rewriting the codec string to plain HEVC for declared DV tracks).
 */
private class VideoCompatTrackOutput(
    private val delegate: TrackOutput,
    private val framing: NalFraming,
    private val stripHdr10Plus: Boolean,
    private val convertAllProfiles: Boolean,
    private val dvRewriteEnabled: Boolean,
    private val convertP7To81: Boolean,
    private val convertP5To81: Boolean,
    private val nativeDvSupported: Boolean,
    private val nonDvDisplayOnDvDevice: Boolean,
    private val displaySupportsDv: Boolean?,
    /** See [DolbyVisionCompatExtractorsFactory.onSniffedDvProfile]. */
    private val onSniffedDvProfile: ((Int) -> Unit)? = null
) : TrackOutput {

    /** True when either per-profile 8.1 conversion (P5/P7) is active. */
    private val convertTo81 = convertP7To81 || convertP5To81

    private enum class Mode { NORMAL, SNIFFING, STRIPPING, STRIP_NALS_ONLY, STRIP_RPU_KEEP_DV }

    private var mode = Mode.NORMAL
    private var sniffRemaining = 0

    /**
     * Whether the track taking the MUTATING strip ([Mode.STRIPPING], the path
     * that rewrites the in-sample parameter sets) is one whose container
     * DECLARED Dolby Vision.
     *
     * Two arrivals share that mode: a declared-DV track on a box with no DV
     * decoder (the 2026-10-15 K83 / NORViNE file), and a plain-HEVC track whose
     * DV signalling only exists in-band (the sniff path, which reaches the mode
     * from [sample] instead of [format]). Only the first is allowed to arm the
     * NAL 40 rule (Fix F8), so the fact lives here rather than being inferred
     * from the codec string at sample time - the sniff path's own log line says
     * its track declared no Dolby Vision at all.
     */
    private var mutatingStripDeclaredDv = false
    private var currentCodecs: String? = null
    // The format the decoder was configured with last: the track's original
    // format until a rewrite branch re-advertises it, and that re-advertised
    // format afterwards. The sniff path reads it to re-emit the format with
    // rewritten VPS/SPS once in-band Dolby Vision is confirmed on a track whose
    // codec config was forwarded verbatim (plain hvc1/hev1 remuxes), and
    // [provideHdr10StaticMetadata] builds on it so the metadata it attaches
    // lands on the format the decoder actually has instead of reverting the
    // relabel (mime and codec string included).
    private var lastFormat: Format? = null
    private var isP5Content = false
    /**
     * True while the current track's samples are routed through the Profile 8.1
     * transform (RPUs rewritten, EL dropped). Per track, not per session: in
     * "P7 → 8.1" mode a P7 track takes the 8.1 route while a P5 track is
     * *stripped* to HDR10 for the GPU color path, and both the transform choice
     * and the HDR10+ handling must follow the track, not the mode.
     */
    private var strippingTo81 = false
    private var nalLengthFieldLength = 4
    private var pendingBuf = ByteArray(0)
    private var pendingLen = 0
    private var stripReported = false

    /**
     * The format [deferHdr10StaticFormat] withheld from the decoder so the first
     * sample could supply its HDR10 static metadata first, or null when nothing
     * is withheld.
     *
     * Non-null only between the extractor's `format()` call for a stripping
     * track whose container declared no static metadata and the first sample of
     * that track, at which point [provideHdr10StaticMetadata] emits it — once,
     * with the metadata the sample's RPU carried. That keeps the decoder's
     * configuration a single event: the 2026-10-15 field report had the metadata
     * attached by a re-emit AFTER the decoder was already configured from the
     * metadata-less format, and the picture stalled at bitrate 0 with
     * `hdrStaticInfo=present` appearing in the log afterwards.
     */
    private var deferredFormat: Format? = null
    /**
     * True once the first sample of this track has been offered the RPU's own
     * HDR10 static metadata (see [provideHdr10StaticMetadata]) on the path whose
     * format already reached the decoder — the in-band case, which cannot defer.
     *
     * One attempt per track, not per sample: the Level 6 block is identical in
     * every RPU of a stream, so a second read would be a second JNI parse for a
     * value that cannot change — and a track whose first RPU has no block never
     * grows one later.
     */
    private var hdr10StaticProvideChecked = false
    // True once this track's codec config (hvcC record / Annex-B parameter
    // sets) was rewritten to single-layer HDR10 at format time. MP4/fMP4
    // samples carry no VPS/SPS, so the per-sample stats below never see them;
    // this flag makes the first-sample log report the config rewrite that
    // actually happened.
    private var initDataRewritten = false
    private val scratch = ParsableByteArray()

    /**
     * Dumps the Format the decoder is about to be configured with — the one
     * window onto the negotiated decoder config this class has.
     *
     * It exists because of the 2026-10-14 byte-diff: the strip itself is proven
     * correct (our output is bit-identical to the reference player's), yet this
     * chipset still stalls on Strip All (`bitrate=0`, decoder gets input, never
     * emits) — so the remaining difference has to be a Format field, not a
     * sample. It is called at EVERY emit, not only the stripping ones, so the
     * capture also shows when the intended path did NOT engage (a passthrough
     * line where a stripped one was expected is itself the finding).
     *
     * Emitted from `format()` and, when a stripping track's format is withheld
     * for the first sample's HDR10 static metadata (see
     * [deferHdr10StaticFormat]), from the emit that happens on that sample
     * instead. Either way it is logged immediately before the format is handed
     * to the decoder, which is before any sample is, so it always precedes the
     * decoder's own first-input-frame line in the capture.
     *
     * [Format] carries no `hdrStaticInfo` field of its own — Media3 puts it on
     * [ColorInfo] — so the presence flag reads through `colorInfo`, and
     * `csd0size` is the first codec-config block (`hvcC` / Annex-B parameter
     * sets) the decoder is initialised from.
     */
    private fun logDecoderFormat(format: Format) {
        Log.i(
            "PLAYER_DV",
            "decoder format: mime=${format.sampleMimeType} " +
                "codecs=${format.codecs ?: "?"} " +
                "hdrStaticInfo=${if (format.colorInfo?.hdrStaticInfo != null) "present" else "absent"} " +
                "colorInfo=${format.colorInfo} " +
                "csd0size=${format.initializationData.getOrNull(0)?.size}"
        )
    }

    /**
     * Gives the decoder this track's HDR10 static metadata, read from the RPU's
     * own Level 6 block, before the first sample reaches it.
     *
     * Two shapes, and which one runs is what this method has to get right:
     *
     *  - the format was WITHHELD by [deferHdr10StaticFormat] (a stripping track
     *    whose container declared no static metadata). It is emitted here, once,
     *    with the metadata already on it — the decoder is configured from a
     *    format that has it, instead of from one without it and then reconfigured
     *    mid-stream. The 2026-10-15 field report is why: the re-emit left the
     *    decoder on the first, metadata-less configuration and the picture
     *    stalled at bitrate 0 while the log said `hdrStaticInfo=present`
     *    afterwards.
     *  - the format already reached the decoder (an in-band DV track the sniff
     *    discovered, whose format had to be emitted before its samples could be
     *    read). The metadata can then only be attached as a format change, as
     *    before, and only when this build can actually read a Level 6 block, the
     *    format carries none already, and its mime is one of the two the DV
     *    rewrite paths configure the decoder with.
     *
     * Either way the read happens on the first sample, immediately BEFORE the
     * in-place transforms below rewrite or remove the RPU — the RPU is stripped
     * from `pendingBuf` in place, so a read after the transform can only ever
     * answer "no RPU".
     *
     * The gap this closes: a Dolby Vision Profile 8 base layer very often has no
     * mastering-display / content-light SEI of its own, and no container
     * declaring the values either (Media3 reads them for Matroska only — its MP4
     * and TS paths never set `hdrStaticInfo`), so stripping the RPU leaves a PQ
     * picture with no mastering display at all. The field log says exactly that:
     * `hdrStaticInfo=absent` next to a decoder that produces no frames.
     *
     * The RPU is the last place the values exist, so they are read from it here
     * — on the way past, on the first sample — and attached as the format's own
     * color info, which is where the reference implementation keeps them and
     * where `MediaFormatUtil` turns them into
     * `MediaFormat.KEY_HDR_STATIC_INFO` for the decoder.
     *
     * Never throws and never blocks: without libdovi, without an RPU, or without
     * a Level 6 block in that RPU the format is emitted exactly as it was — the
     * strip is not allowed to depend on this.
     */
    private fun provideHdr10StaticMetadata(sampleLen: Int) {
        val deferred = deferredFormat
        if (deferred != null) {
            deferredFormat = null
            val static = staticInfoFromPending(sampleLen)
            val out = if (static != null) {
                deferred.buildUpon().setColorInfo(dvHdr10ColorInfoWith(static)).build()
            } else {
                deferred
            }
            lastFormat = out
            Log.i(
                "PLAYER_DV",
                if (static != null) {
                    "HDR10 static metadata provided from the RPU's Level 6 block " +
                        "(first format, hdrStaticInfo=present, codecs=${out.codecs ?: "?"})"
                } else {
                    "First format emitted with hdrStaticInfo=absent: this RPU carries no " +
                        "Level 6 block (codecs=${out.codecs ?: "?"})"
                }
            )
            logDecoderFormat(out)
            delegate.format(out)
            return
        }
        if (hdr10StaticProvideChecked) return
        hdr10StaticProvideChecked = true
        val current = lastFormat ?: return
        // The two mimes the DV rewrite paths configure the decoder with: the
        // relabeled / full-strip track (video/hevc), and the declared-DV track
        // that the no-relabel trial leaves declared (`video/dolby-vision`) while
        // its samples are stripped — the shape the 2026-10-14 field log's
        // `hdrStaticInfo=absent` came from.
        if (current.sampleMimeType != MimeTypes.VIDEO_H265 &&
            current.sampleMimeType != MimeTypes.VIDEO_DOLBY_VISION
        ) {
            return
        }
        // The container, or an earlier copy of this step, already said it.
        if (current.colorInfo?.hdrStaticInfo != null) return
        val static = staticInfoFromPending(sampleLen) ?: return
        val withStatic = current.buildUpon()
            .setColorInfo(dvHdr10ColorInfoWith(static))
            .build()
        lastFormat = withStatic
        Log.i(
            "PLAYER_DV",
            "HDR10 static metadata provided from the RPU's Level 6 block " +
                "(mid-stream format change, hdrStaticInfo=present, codecs=${current.codecs ?: "?"})"
        )
        logDecoderFormat(withStatic)
        delegate.format(withStatic)
    }

    /**
     * Reads the RPU's Level 6 block out of the first [sampleLen] bytes of
     * `pendingBuf`, or null when there is nothing to read — see
     * [staticInfoFromRpU]. The framing / `nalLengthFieldLength` pair is the same
     * one the strip itself is handed.
     */
    private fun staticInfoFromPending(sampleLen: Int): ByteArray? {
        val nalFormat =
            if (framing == NalFraming.LENGTH_DELIMITED) {
                DoviBridge.NAL_FORMAT_LENGTH_DELIMITED
            } else {
                DoviBridge.NAL_FORMAT_ANNEX_B
            }
        return staticInfoFromRpU(pendingBuf, sampleLen, nalFormat, nalLengthFieldLength)
    }

    /**
     * Withholds a stripping track's format from the decoder until its first
     * sample has been read, so the RPU's HDR10 static metadata can be in the
     * format the decoder is configured with — the only format it needs, instead
     * of a metadata-less one it is reconfigured out of mid-stream.
     *
     * Only a format that can actually gain metadata is withheld: this build must
     * have libdovi (the only reader of a Level 6 block), the track's samples must
     * actually be stripped (either stripping mode), its color info must carry no
     * static metadata already, and its mime must be one of the two the DV
     * rewrite paths configure the decoder with.
     *
     * @return true when the format was withheld, in which case the caller must
     *     not hand it to the decoder: [provideHdr10StaticMetadata] emits it on
     *     the first sample instead.
     */
    private fun deferHdr10StaticFormat(format: Format): Boolean {
        if (!DoviBridge.available) return false
        if (mode != Mode.STRIPPING &&
            mode != Mode.STRIP_NALS_ONLY &&
            mode != Mode.STRIP_RPU_KEEP_DV
        ) {
            return false
        }
        if (format.colorInfo?.hdrStaticInfo != null) return false
        if (format.sampleMimeType != MimeTypes.VIDEO_H265 &&
            format.sampleMimeType != MimeTypes.VIDEO_DOLBY_VISION
        ) {
            return false
        }
        deferredFormat = format
        Log.i(
            "PLAYER_DV",
            "Decoder format withheld until the first sample so its HDR10 static metadata " +
                "can be in it (hdrStaticInfo=absent in the container, codecs=${format.codecs ?: "?"})"
        )
        return true
    }

    /**
     * Emits a format [deferHdr10StaticFormat] withheld, with no sample to read an
     * RPU out of.
     *
     * It exists for the paths that can reach the delegate's sample methods before
     * any MAIN sample part does — a non-MAIN sample-data part, or a metadata-only
     * (zero-length) sample. Handing the delegate sample bytes before its format
     * would be out of order, and emitting here is only ever a deferral of a call
     * that would otherwise have happened in `format()`.
     */
    private fun flushDeferredFormatUnmodified() {
        val deferred = deferredFormat ?: return
        deferredFormat = null
        lastFormat = deferred
        logDecoderFormat(deferred)
        delegate.format(deferred)
    }

    override fun durationUs(durationUs: Long) = delegate.durationUs(durationUs)

    override fun format(format: Format) {
        currentCodecs = format.codecs
        lastFormat = format
        isP5Content = DolbyVisionCompat.isP5Profile(format.codecs)
        Log.i(
            "PLAYER_DV",
            "Compat video format mime=${format.sampleMimeType} codecs=${format.codecs ?: "?"} P5=${isP5Content}"
        )
        // A (re)emitted format starts a fresh sample window (seek / re-init), and
        // supersedes anything this track withheld from the decoder before this
        // one arrived.
        pendingLen = 0
        deferredFormat = null
        hdr10StaticProvideChecked = false
        // A (re)emitted format is a fresh answer about the container, and this
        // one is re-earned below only by the declared-DV strip branch.
        mutatingStripDeclaredDv = false
        // 8.1 conversion is per-profile: only declared P5/P7 streams whose
        // toggle is on are rewritten — the codec stays in the dvhe/dvh1 family
        // (so the Dolby Vision pipeline still engages) with the profile digits
        // changed to 08, the VPS is forced to a single layer, the enhancement
        // layer NALs are dropped, and every RPU is rewritten to 8.1 metadata
        // with a fresh CRC. P4 / P8 declared streams have no matching to81Codec
        // and follow the mode's default handling below.
        // The 8.1 rewrite is a true conversion only for Profile 7: its base
        // layer IS HDR10, so relabeling the profile digits ("dvhe.07" →
        // "dvhe.08"), dropping the enhancement layer and re-emitting the RPUs as
        // 8.1 metadata (the dovi_tool mode-2 transform) leaves pixels the
        // display can render exactly as 8.1 declares them. Profile 5 is not
        // that: its pixels are ICtCp, and no bitstream-level rewrite changes
        // that, so relabeling P5 as 8.1 hands the display ICtCp interpreted as
        // Rec.2020 PQ — the green and purple picture. P5 therefore never takes
        // this route; the P5 conversion below strips it for the GPU color path
        // instead.
        val to81Rewrite =
            if (convertTo81) DolbyVisionCompat.to81Codec(format.codecs, convertP7To81, false)
            else null
        strippingTo81 = to81Rewrite != null
        if (to81Rewrite != null) {
            Log.i(
                "PLAYER_DV",
                "Declared Dolby Vision (codecs=${format.codecs ?: "?"}) — converting to " +
                    "Profile 8.1 ($to81Rewrite): single-layer VPS, EL dropped, RPUs rewritten"
            )
            var builder = format.buildUpon().setCodecs(to81Rewrite)
            // Keep the original declared DV codec (e.g. "dvhe.07.06") on the
            // label so the player UI / P5 detection can badge the source profile.
            if (!format.codecs.isNullOrBlank()) {
                builder = builder.setLabel(format.codecs)
            }
            builder = builder.setInitializationData(
                rewriteInitData(format.initializationData)
            )
            val converted = builder.build()
            mode = Mode.STRIPPING
            logDecoderFormat(converted)
            if (!deferHdr10StaticFormat(converted)) delegate.format(converted)
            return
        }
        // When DV conversion is disabled (the DV setting is Off and only the
        // HDR10+ strip / 8.1 toggles are on), declared DV tracks whose profile
        // is not 8.1-converted must pass through untouched — no codec rewrite,
        // no RPU strip.
        // P5 conversion (the "P5 → HDR10" switch in Settings): Profile 5 has no
        // HDR10 base layer, so the only handling that can produce correct colors
        // is to strip the DV metadata and let the player's GPU color path
        // convert the ICtCp planes to Rec.2020 PQ — the same shape "Strip All"
        // produces for P5, and the color path engages alongside this toggle (see
        // p5GlesPathWanted in the player). The declared codec stays on the
        // format label so the player still recognizes the source as P5.
        // F1 (spec 2026-11-27, revised): the toggle is no longer the only way
        // P5 reaches this arm. With no native passthrough this session — a
        // recorded decoder refusal, a box with no DV decoder, or a DV decoder
        // driving a non-DV display — P5 has no path to the vendor decoder that
        // can produce colours, so it takes the same strip + GPU colour route
        // the toggle takes. While passthrough IS available the track is not
        // touched: native Dolby Vision is the preferred path, and Auto must not
        // strip a profile the display can show (see P5AutoRecovery, and its
        // note on why there is no decoder blocklist here).
        val p5Conversion =
            P5AutoRecovery.stripP5ForGpuPath(
                declaredP5 = DolbyVisionCompat.isP5Profile(format.codecs),
                convertAllProfiles = convertAllProfiles,
                dvRewriteEnabled = dvRewriteEnabled,
                convertP5To81 = convertP5To81,
                nativeDvPassthrough = nativeDvSupported
            )
        val dvRewrite = when {
            p5Conversion -> DolbyVisionCompat.HDR10_CODEC
            dvRewriteEnabled -> DolbyVisionCompat.hdr10Codec(format.codecs, convertAllProfiles)
            else -> null
        }
        // Profiles 4/8 are single-layer streams whose base layer is already
        // standard HDR10 HEVC. On a device with a native Dolby Vision decoder
        // they play untouched through the platform DV pipeline — the DV decoder
        // consumes the RPU NALs and the platform downconverts for non-DV sinks —
        // so no mutation is needed. Mutating them is exactly what MTK-class DV
        // hardware chokes on: re-advertising as hvc1 and stripping the RPUs
        // leaves the HEVC decoder configured OK but stalling with zero output
        // frames. The strip path below is only for devices without a DV decoder
        // (where the base layer must be played as plain HDR10) — except in the
        // explicit "Strip All" mode, which is the user telling us the display
        // has NO Dolby Vision at all and every profile must become HDR10.
        // A DV-capable device (e.g. a Fire TV Stick advertising video/dolby-
        // vision) does NOT imply a DV-capable display: on such combos the
        // platform DV pipeline does not reliably downconvert for the non-DV TV
        // (black screen with audio), so Strip All must override the passthrough
        // and always strip P4/P8 to HDR10. On those devices without a DV
        // decoder, forwarding the in-band DV RPU / HDR10+ metadata NALs
        // untouched makes some decoders re-emit their output format on every
        // frame ("Resolution change XxX to XxX" at video fps) and the compositor
        // drops the frames — black screen with audio. But stripping the
        // metadata while leaving the Dolby Vision VPS in place is worse: the
        // decoder sits in DV mode waiting for RPUs that never arrive and stalls
        // completely (input frames in, zero output). So for these profiles:
        // re-advertise as plain HEVC, rewrite the VPS to a clean single-layer
        // parameter set, and strip the metadata NALs (62/63 + layerId>0 +
        // HDR10+ SEI per toggle) — every other byte bit-exact.
        // Passthrough suppression is the player telling us this box's Dolby
        // Vision decoder has already hard-failed (OMX_ErrorInsufficientResources,
        // 0x80001000), so handing it Dolby Vision again cannot work — it has to
        // become HDR10, exactly as Strip All forces. dvRewrite is null for
        // declared P4/P8 (they are already HDR10-base, so Auto's "P7 → 8.1"
        // rewrite does not target them), which is why suppression used to change
        // nothing at all for those profiles: the stream went to the vendor DV
        // decoder anyway and failed the same way on every title. P8 is the
        // profile these 4K web-DL remuxes carry, so this was the whole
        // suppression not working.
        val hdr10BaseLayerProfile = DolbyVisionCompat.isHdr10BaseLayerProfile(format.codecs)
        val rewriteCodec =
            dvRewrite ?: if (
                dvRewriteEnabled && !nativeDvSupported && !convertAllProfiles &&
                hdr10BaseLayerProfile
            ) {
                DolbyVisionCompat.hdr10Codec(format.codecs, true)
            } else null
        if (rewriteCodec != null && hdr10BaseLayerProfile) {
            // The relabel advertises a plain-HEVC codec string to the decoder.
            // HDR10_CODEC is a generic Main10@L5.1 guess; MTK-class decoders
            // check the advertised tier/level against the SPS and emit zero
            // output frames when they disagree (field: dvhe.08.06 = High tier
            // Level 5.0, advertised as L153). Derive the true string from the
            // track's own SPS and only guess when it cannot be parsed.
            val spsCodec = DolbyVisionCompat.hevcCodecFromInitData(format.initializationData)
            val relabelCodec = spsCodec ?: rewriteCodec
            val codecSrc = if (spsCodec != null) "sps" else "fallback"
            val handling = selectHdr10BaseHandling(
                nativeDvSupported = nativeDvSupported,
                nonDvDisplayOnDvDevice = nonDvDisplayOnDvDevice,
                convertAllProfiles = convertAllProfiles,
                // The display's own capability, which "Strip All" is the mode
                // that cannot be answered without: `nonDvDisplayOnDvDevice` is
                // false there by construction (it is the Auto combination), so
                // a factory that only looked at IT could never take the keep-DV
                // arm — and one that guessed from its absence would take it on a
                // DV display.
                displaySupportsDv = displaySupportsDv
            )
            if (handling == Hdr10BaseHandling.PASSTHROUGH) {
                Log.i(
                    "PLAYER_DV",
                    "Declared Dolby Vision (codecs=${format.codecs ?: "?"}) — device has a " +
                        "native Dolby Vision decoder: passing through as Dolby Vision " +
                        "(no strip — HDR10-base profiles play natively)"
                )
                mode = Mode.NORMAL
                logDecoderFormat(format)
                delegate.format(format)
                return
            }
            if (handling == Hdr10BaseHandling.RELABEL_ONLY) {
                // DV-decoder box, non-DV display (Auto): re-advertise the HDR10
                // base layer as plain HEVC, rewrite the codec config's VPS to a
                // clean single-layer parameter set — the decoder configured from
                // a DV-flagged VPS and then waited for the RPUs this drops —
                // and strip the DV RPU/EL and the HDR10+ SEI in place. The
                // SPS/PPS are not rewritten and neither is any in-sample
                // parameter set. Mutating the in-sample sets is
                // what stalls MTK-class decoders (field: Strip All = configure
                // OK, zero frames); leaving the in-band DV RPU / HDR10+ SEI in
                // the stream is what makes the decoder re-emit its output
                // format on every frame and the compositor drop the frames
                // (black screen with audio). The RPU used to be KEPT here on
                // the theory that dropping it left a DV-flagged track with no
                // DV metadata and the decoder stalled — but that arm was only
                // ever field-run with the WRONG codec string (the SPS-derived
                // one landed after it), and the reference player's "Always
                // Strip DV" plays this chipset RPU-dropped with a correct codec string. The
                // relabel drops it too: RPU-dropped + correct codec string is
                // the combination that has picture — and as of the 2026-10-11
                // capture the rewritten color info also carries the container's
                // HDR10 static metadata (see [dvHdr10ColorInfoFor]): every other
                // visible parameter already matched the reference config, and
                // hdrStaticInfo was the remaining difference. The base layer is
                // standard HDR10; Mode.STRIP_NALS_ONLY isolates this experiment from
                // transformAnnexB, which rewrites the VPS in-sample.
                // The construction is stepwise: the full relabel (declared codec
                // on the label + HDR10 color info) first, then a minimal
                // codecs+mime-only relabel if that throws. A single construction
                // failure is not hypothetical — a 2026-10-10 field capture
                // (dvhe.08.10, AFTKRT) had it throw and fall back to native DV,
                // which black-screened with per-frame "Resolution change" spam.
                // Shipping the minimal relabel both recovers the working path and
                // identifies which step threw. The success log is emitted only
                // AFTER the build, so it can never announce a relabel that did
                // not happen.
                // Both relabel arms force this rewrite now. It is the same
                // decision the DV-hardware reroute below takes, for the same
                // reason: this arm's samples are the Kotlin stripper's too
                // (`kotlinOnly` in Mode.STRIP_NALS_ONLY is the stripper both
                // arms use), and a DV-flagged VPS left on a track whose RPU
                // NALs were removed is the zero-output stall the rewrite closes
                // - the decoder configures from it and then waits for metadata
                // that never arrives (2026-10-15, a declared dvhe.08.06 track,
                // no picture, then the fallback).
                //
                // The libdovi gate that used to stand here is gone. It was the
                // Nuvio-parity arm: Nuvio's `stripRpuOnly` strips the samples
                // and never touches the codec config, and the 2026-10-13 field
                // run on a Fire TV Stick 4K Max + non-DV TV is where it came
                // from - libdovi's strip plus this rewritten VPS came up as a
                // solid green picture at 62 kbps, where Nuvio renders. That
                // combination cannot occur on either arm any more, because
                // neither relabel site hands its samples to libdovi: the
                // Kotlin surgery is what runs, and this rewrite is exactly what
                // closes ITS stall (the mutating strip and the in-band sniff
                // path both keep it for that reason). So the rule this file
                // follows is unconditional here: once the RPU is gone the track
                // has to be HEVC/HDR10 in the label AND in the parameter set,
                // whichever mode got us here.
                //
                // [relabelTargetFor]'s skipVpsRewrite parameter is retained - it
                // is the same shape as skipRelabel below and a future caller may
                // want the Nuvio arm - but no call site takes it, exactly as
                // with skipRelabel.
                val skipVpsRewrite = false
                // The 2026-10-14 no-relabel test is REMOVED: it field-failed
                // that same night. Leaving the track declared as
                // video/dolby-vision while the RPU NALs are stripped leaves a
                // MediaTek DV decoder in DV mode, waiting for RPUs that never
                // arrive, and it outputs no frame at all (configure OK, zero
                // output, watchdog, then the identical stall through the
                // surface reset + TextureView retry). Strip-RPU + keep-DV-label
                // is the poisoned combination; the relabel is what takes the
                // decoder out of DV mode, so it runs unconditionally here.
                val skipRelabel = false
                val relabel = relabelTargetFor(format, skipVpsRewrite = skipVpsRewrite, skipRelabel = skipRelabel)
                val relabeled =
                    if (relabel.relabelSkipped) null else relabelDvFormat(relabel.format, relabelCodec)
                if (relabeled != null || relabel.relabelSkipped) {
                    // Reported from the format that is actually handed to the
                    // decoder, not from the source: the field test reads this to
                    // tell whether the container even carried HDR10 static
                    // metadata.
                    val presented = relabeled?.format ?: relabel.format
                    val hdrStatic =
                        if (presented.colorInfo?.hdrStaticInfo != null) "preserved"
                        else "absent"
                    val advertised = if (relabeled != null) {
                        "re-advertising as hvc1 $relabelCodec " +
                            "(${relabeled.attempt.name.lowercase()} relabel)"
                    } else {
                        "keeping the declared codec ${format.codecs ?: "?"} (no relabel)"
                    }
                    Log.i(
                        "PLAYER_DV",
                        "Declared Dolby Vision (codecs=${format.codecs ?: "?"}) — DV box, non-DV " +
                            "display: $advertised, samples: HDR10+ SEI " +
                            "stripped, RPU dropped, " +
                            "relabel=${relabelOutcome(relabel.relabelSkipped)} " +
                            "vpsRewrite=${vpsRewriteOutcome(skipVpsRewrite, relabel.vpsRewritten)} " +
                            "spsRewrite=${spsRewriteOutcome(skipVpsRewrite, relabel.spsOutcome)} " +
                            "vpsRewritten=${relabel.vpsRewritten} " +
                            "(config VPS+SPS rewritten, PPS untouched) " +
                            "(nativeDv=$nativeDvSupported stripAll=$convertAllProfiles)" +
                            " codecSrc=$codecSrc hdrStaticInfo=$hdrStatic"
                    )
                    // The decoder is configured from `presented` alone — the
                    // relabel's format, not the container's. When it declared no
                    // HDR10 static metadata, that configuration is withheld here
                    // and happens on the first sample instead, with the RPU's
                    // Level 6 values already in it (see [deferHdr10StaticFormat]).
                    lastFormat = presented
                    // The relabel is bit-exact and the removal is in-place: the
                    // only parameter sets touched are the codec config's VPS and
                    // SPS, both rewritten by relabelTargetFor above — or both
                    // left byte-exact while the libdovi gate skips that rewrite —
                    // and the only sample-side change is the strip (see
                    // Mode.STRIP_NALS_ONLY). The config's SPS is rewritten here
                    // because the decoder parses the config before any sample:
                    // a DV-flagged SPS puts MTK-class decoders into DV mode at
                    // configure time and they then wait for the RPUs this drops
                    // (the 2026-10-16 zero-output stall, where every other
                    // DV-flagged byte had already been rewritten).
                    // The mode goes first: [deferHdr10StaticFormat] reads it to
                    // decide whether this format may be withheld for the first
                    // sample's metadata.
                    mode = Mode.STRIP_NALS_ONLY
                    logDecoderFormat(presented)
                    if (!deferHdr10StaticFormat(presented)) delegate.format(presented)
                } else {
                    mode = Mode.NORMAL
                    logDecoderFormat(format)
                    delegate.format(format)
                }
                return
            }
            if (handling == Hdr10BaseHandling.STRIP_RPU_KEEP_DV) {
                // The reference player's "Always Strip DV", and the one arm that
                // is NOT this file's relabel: on a DV decoder driving a NON-DV
                // display, every relabel-and-rewrite variant is field-dead on
                // this chipset (declared P8 dvhe.08.06, Fire TV Stick 4K Plus,
                // OMX.MTK.VIDEO.DECODER.HEVC: relabel-only, relabel + config VPS
                // rewrite, in-sample VPS/SPS rewrite with the NAL-40 drop, and
                // the config SPS rewrite all configure OK and emit nothing).
                //
                // What differs here is what is LEFT ALONE, not what is removed:
                //
                //  - the track stays declared as Dolby Vision (`video/dolby-
                //    vision` + the container's own `dvhe.08.06`), so the box's
                //    own DV hardware decoder — ExoPlayer's own choice for that
                //    mime, no custom MediaCodecSelector involved — takes it
                //    instead of the HEVC decoder that produces zero frames;
                //  - the codec config (VPS/SPS/PPS) is forwarded byte-identical,
                //    so the decoder is configured from exactly the bytes the
                //    muxer wrote;
                //  - every SEI NAL is kept, the DV vendor SEI (39/40) included,
                //    which is the half `Mode.STRIP_NALS_ONLY` deliberately drops
                //    there (it arms the declared-DV suffix-SEI rule) — the
                //    reference player never strips those NALs;
                //  - and the samples lose only the RPU (62) and the enhancement
                //    layer (63, plus `layerId > 0`), the
                //    `DolbyVisionCompat.stripAnnexB` rule the reference's
                //    `HevcDvRpuStripper` is named for. With the RPU gone the DV
                //    decoder has no dynamic metadata left and falls back to
                //    HDR10 output, which is what the sink can show.
                //
                // The 2026-10-14 no-relabel trial is NOT this arm, and the
                // difference is the reason it gets another field run rather
                // than inheriting that night's verdict: the trial stripped the
                // HDR10+ SEI and the declared-DV suffix SEI along with the RPU —
                // it reached the strip with the HDR10+ rule forced on and the
                // declared-DV suffix rule armed — i.e. it removed Dolby Vision
                // signalling from a track it still declared as Dolby Vision. Nothing is
                // removed here but the RPU/EL, and the HDR10+ SEI follows the
                // existing user toggle exactly as on every other path.
                //
                // The one thing added is additive and already accepted on this
                // path: the RPU's Level 6 HDR10 static metadata, read before
                // the strip and attached to the format (see
                // [deferHdr10StaticFormat] / [provideHdr10StaticMetadata]).
                val hdrStatic =
                    if (format.colorInfo?.hdrStaticInfo != null) "preserved" else "absent"
                Log.i(
                    "PLAYER_DV",
                    "Declared Dolby Vision (codecs=${format.codecs ?: "?"}) — DV-decoder " +
                        "hardware, non-DV display (Strip All): stripRpuKeepDv=applied " +
                        "RPU/EL NALs dropped, every SEI NAL kept, codec config forwarded " +
                        "byte-identical, still declared as Dolby Vision so this box's DV " +
                        "decoder takes it — relabel=skipped(keepDv) " +
                        "vpsRewrite=skipped(keepDv) spsRewrite=skipped(keepDv) " +
                        "(nativeDv=$nativeDvSupported stripAll=$convertAllProfiles " +
                        "displaySupportsDv=$displaySupportsDv) codecSrc=$codecSrc " +
                        "hdrStaticInfo=$hdrStatic"
                )
                // The mode goes first: [deferHdr10StaticFormat] reads it to
                // decide whether this format may be withheld for the first
                // sample's metadata, and this path emits the container's format
                // itself — no relabel, so no relabel failure to log either.
                mode = Mode.STRIP_RPU_KEEP_DV
                lastFormat = format
                logDecoderFormat(format)
                if (!deferHdr10StaticFormat(format)) delegate.format(format)
                return
            }
            if (hdr10BaseLayerProfile && nativeDvSupported) {
                // DV-decoder hardware: the mutating strip (VPS rewrite + RPU
                // removal) is field-dead here — zero-frame stall, proven twice.
                // P4/P8 take the working path instead: relabel to hvc1/HDR10,
                // strip the HDR10+ SEI and the RPU/EL, and rewrite the codec
                // config's VPS to a clean single-layer set (the SPS/PPS stay as
                // they are). Same relabel the Auto non-DV-display branch above
                // uses; this is where "Strip All" — and the 0x80001000 rescue,
                // which forces Strip All for the session — lands on such a box.
                // Boxes WITHOUT a DV decoder keep the mutating strip below: it
                // is the tested working path there, so it is left alone.
                // Rewriting the config VPS here is where the declared-DV stall
                // was fixed first (2026-10-15): codecs=dvhe.08.06, mode=Strip
                // All, vpsRewrite=skipped(libdovi), RPU NALs removed while the
                // VPS still described Dolby Vision - the decoder configured
                // from it, waited for metadata that never arrives, produced zero
                // output frames, and the session fell back. Same poison the
                // mutating strip below and the in-band sniff path both close
                // with this rewrite. This is where "Strip All" (and the
                // 0x80001000 rescue that forces it) lands on a DV-capable box.
                // Neither relabel arm takes the libdovi gate any more (see the
                // Auto branch above for why it went), so the two sites now make
                // the same decision.
                //
                // Same single-layer parameter sets the in-band path re-emits:
                // the VPS AND the SPS are rewritten (the config is parsed before
                // any sample, so a DV-flagged SPS arms the same stall the VPS
                // does — see the Auto branch above), the PPS stays byte-identical,
                // and the codec string advertised above was derived from the
                // ORIGINAL SPS before the rewrite
                // ([DolbyVisionCompat.rewriteRelabelInitData] covers the
                // length-delimited, hvcC and Annex-B codec configs).
                val skipVpsRewrite = false
                // The same removed no-relabel test and the same 2026-10-14
                // field failure as the Auto branch above (see
                // [relabelTargetFor]): a stripped track left declared as
                // video/dolby-vision stalls this box's DV decoder with zero
                // output too, so the relabel runs unconditionally.
                val skipRelabel = false
                val relabel = relabelTargetFor(format, skipVpsRewrite = skipVpsRewrite, skipRelabel = skipRelabel)
                val relabeled =
                    if (relabel.relabelSkipped) null else relabelDvFormat(relabel.format, relabelCodec)
                if (relabeled != null || relabel.relabelSkipped) {
                    val presented = relabeled?.format ?: relabel.format
                    val hdrStatic =
                        if (presented.colorInfo?.hdrStaticInfo != null) "preserved"
                        else "absent"
                    val advertised = if (relabeled != null) {
                        "re-advertising as hvc1 $relabelCodec " +
                            "(${relabeled.attempt.name.lowercase()} relabel)"
                    } else {
                        "keeping the declared codec ${format.codecs ?: "?"} (no relabel)"
                    }
                    Log.i(
                        "PLAYER_DV",
                        "Declared Dolby Vision (codecs=${format.codecs ?: "?"}) — DV-decoder " +
                            "hardware: $advertised, samples: HDR10+ SEI " +
                            "stripped, RPU dropped, " +
                            "relabel=${relabelOutcome(relabel.relabelSkipped)} " +
                            "vpsRewrite=${vpsRewriteOutcome(skipVpsRewrite, relabel.vpsRewritten)} " +
                            "spsRewrite=${spsRewriteOutcome(skipVpsRewrite, relabel.spsOutcome)} " +
                            "vpsRewritten=${relabel.vpsRewritten} " +
                            "(config VPS+SPS rewritten, PPS untouched) " +
                            "(the mutating strip is field-dead here)" +
                            " codecSrc=$codecSrc hdrStaticInfo=$hdrStatic"
                    )
                    // As in the branch above: the decoder is configured from
                    // `presented`, which a relabel may have re-advertised — and
                    // withheld until the first sample when it carries no static
                    // metadata of its own.
                    lastFormat = presented
                    mode = Mode.STRIP_NALS_ONLY
                    logDecoderFormat(presented)
                    if (!deferHdr10StaticFormat(presented)) delegate.format(presented)
                } else {
                    mode = Mode.NORMAL
                    logDecoderFormat(format)
                    delegate.format(format)
                }
                return
            }
            Log.i(
                "PLAYER_DV",
                "Declared Dolby Vision (codecs=${format.codecs ?: "?"}) — HDR10 base layer: " +
                    "re-advertising as hvc1, rewriting VPS to single-layer HDR10, " +
                    "stripping DV RPU/EL + HDR10+ metadata NALs " +
                    "(nativeDv=$nativeDvSupported stripAll=$convertAllProfiles)"
            )
            // Building the stripped Format must never be able to fail the load.
            // This branch runs on the RESCUE path: the player has already seen
            // the hardware Dolby Vision decoder refuse this stream
            // (0x80001000), forced the strip on, and is relying on the retry
            // ladder to find something that works. Throwing out of format()
            // destroyed that: the rewritten Format construction raised
            // IllegalStateException inside VideoCompatTrackOutput, the load
            // task died as a SOURCE error (`Unexpected IllegalStateException`)
            // that the ladder has no case for, and the player rebuilt itself
            // forever with the identical failure — a DV file that could not be
            // played at all, on a box whose DV decoder was never going to
            // accept it. Degrade to "no rewrite" instead: pass the original
            // format through and let the ladder move on (another renderer,
            // the FFmpeg software path, the MPV engine).
            val stripped = runCatching {
                // The advertised string has to describe the parameter sets this
                // path actually SENDS. The mutating strip rewrites the codec
                // config's VPS *and* SPS ([rewriteInitData] ->
                // DolbyVisionCompat.rewriteInitDataVps -> rewriteCodecConfig,
                // whose rewriteSpsToHdr10 patches the SPS
                // general_profile_tier_level to clean Main10 / Main tier) and
                // transformAnnexB rewrites the in-sample sets too, so the
                // shipping `hvc1.2.4.L153.B0` guess has to agree with that
                // rewritten SPS's level: advertising 5.1 beside an SPS saying
                // 5.0 is the same advertised-string-vs-SPS disagreement the two
                // relabel arms closed, and a decoder that verifies the two
                // before emitting output takes the frame and produces nothing.
                //
                // Derived from the REWRITTEN config and not from the pre-rewrite
                // csd SPS: the source PTL of a declared-DV track routinely names
                // a proprietary profile / High tier that this path no longer
                // sends, so a string taken from it would advertise a parameter
                // set the decoder never sees. The guess stays the fallback for
                // the containers whose rewritten config carries no parseable SPS.
                val rewrittenInitData = rewriteInitData(format.initializationData)
                val advertisedCodec =
                    DolbyVisionCompat.hevcCodecFromInitData(rewrittenInitData) ?: rewriteCodec
                var builder = format.buildUpon().setCodecs(advertisedCodec)
                // Keep the original declared DV codec (e.g. "dvhe.08.06") on the
                // label so the player UI can badge the profile playing as HDR10.
                if (!format.codecs.isNullOrBlank()) {
                    builder = builder.setLabel(format.codecs)
                }
                if (format.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION) {
                    builder = builder.setSampleMimeType(MimeTypes.VIDEO_H265)
                }
                builder = builder.setInitializationData(rewrittenInitData)
                // The rewritten format must carry explicit HDR10 color metadata,
                // same as the general strip path below — declared DV tracks don't
                // reliably have Format.colorInfo populated coming out of the
                // wrapping extractor chain, and buildUpon() only carries over
                // whatever was already there. Without KEY_COLOR_TRANSFER /
                // STANDARD / RANGE on the negotiated MediaFormat, MTK-class OMX
                // decoders can accept 10-bit input samples and never emit an
                // output frame — this is what was actually happening on P4/P8
                // sources, not a VPS problem (P8/P4 usually carry no VPS
                // extension to begin with, so vpsRewritten=false here is normal).
                builder.build().buildUpon().setColorInfo(dvHdr10ColorInfoFor(format)).build()
            }
            val strippedFormat = stripped.getOrNull()
            if (strippedFormat != null) {
                mode = Mode.STRIPPING
                // This is the one arrival at the mutating strip that saw a
                // container declare Dolby Vision, so it is the one that arms the
                // declared-DV NAL 40 rule on its samples (Fix F8).
                mutatingStripDeclaredDv = true
                logDecoderFormat(strippedFormat)
                if (!deferHdr10StaticFormat(strippedFormat)) delegate.format(strippedFormat)
                // This branch re-advertises the track too (mime + codec +
                // rewritten codec config), so it is the stripped format the
                // RPU's static metadata has to be attached to.
                lastFormat = strippedFormat
            } else {
                // Logged loudly and with the cause: the next capture has to show
                // that the rewrite was abandoned rather than a load failure.
                Log.w(
                    "PLAYER_DV",
                    "DV strip rewrite failed (${stripped.exceptionOrNull()?.javaClass?.simpleName}: " +
                        "${stripped.exceptionOrNull()?.message}) — playing the stream unchanged " +
                        "instead of failing the load",
                    stripped.exceptionOrNull()
                )
                mode = Mode.NORMAL
                logDecoderFormat(format)
                delegate.format(format)
            }
            return
        }
        mode = when {
            // Declared Dolby Vision (dvcc present) with DV conversion enabled:
            // the "P7 → 8.1" mode rewrites only Profile 7 (via to81Codec above),
            // "Strip All" rewrites every profile (4/5/7/8). Strip from the
            // first sample and rewrite the codec string so Media3 never queries
            // a DV decoder. P5 (ICtCp) keeps this path: its pixels are not
            // HDR10, so the downstream GLES shader / FFmpeg conversion needs
            // the rewritten stream.
            dvRewrite != null -> Mode.STRIPPING
            // No DV marker in the codec string — plain HEVC might still carry
            // in-band RPU when the muxer omitted the dvcc box (remuxes). Sniff
            // the first samples for NAL type 62/63 — and for HDR10+ SEIs when
            // that toggle is on.
            isPlainHevc(format) -> {
                sniffRemaining = SNIFF_BUDGET_SAMPLES
                Mode.SNIFFING
            }
            else -> Mode.NORMAL
        }
        if (framing == NalFraming.LENGTH_DELIMITED) {
            nalLengthFieldLength = nalLengthFieldLength(format)
        }
        if (dvRewrite != null) {
            Log.i(
                "PLAYER_DV",
                "Declared Dolby Vision (codecs=${format.codecs ?: "?"}) — rewriting to HEVC HDR10"
            )
            // Profile 5 (dvhe.05/dvh1.05) is single-layer ICtCp with no HDR10
            // base layer, so the codec rewrite yields plain HEVC whose pixel
            // data is still ICtCp, not Rec.2020 PQ. The injected HDR10 color
            // metadata will at least make the display treat it as HDR rather
            // than falling back to washed-out SDR.
            //
            // For true P5→HDR10 color conversion, the ICtCp pixel data must be
            // converted to Rec.2020 PQ. This requires software decoding (FFmpeg)
            // with pixel-level color space conversion, since the hardware decoder
            // outputs ICtCp pixel values that the display interprets as Rec.2020
            // PQ (giving wrong colors). The FFmpeg path handles this via its
            // internal color space conversion when fed the correct input/output
            // colorspace parameters.
            //
            // The pixel-level conversion is applied by the FFmpeg renderer when
            // P5 content is detected — see NativePlayerActivity for the decoder
            // selection logic that forces FFmpeg for P5 streams.
            // The init data is rewritten just below, so the codec string this
            // format advertises is DERIVED from it rather than left as the fixed
            // guess: an "hvc1.2.4.L153.B0" that disagrees with the VPS/SPS the
            // decoder is handed is the MTK stall class the rescue arm already
            // fixed - the decoder configures from one and is fed the other - and
            // this arm rewrites the config too.
            val rewrittenInitData = rewriteInitData(format.initializationData)
            var builder = format.buildUpon().setCodecs(
                DolbyVisionCompat.hevcCodecFromInitData(rewrittenInitData) ?: dvRewrite
            )
            // Keep the original declared DV codec (e.g. "dvhe.07.06") on the
            // rewritten format so the player UI can badge the exact profile
            // that was converted ("DV P7 → HDR10"). The decoder selection
            // only reads codecs / mime, so the label is safe metadata here.
            if (!format.codecs.isNullOrBlank()) {
                builder = builder.setLabel(format.codecs)
            }
            if (format.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION) {
                builder = builder.setSampleMimeType(MimeTypes.VIDEO_H265)
            }
            builder = builder.setInitializationData(rewrittenInitData)
            val rewritten = builder.build()
            // When DV is stripped, the resulting stream is plain HDR10 HEVC.
            // Inject correct HDR10 color metadata (ST.2084 PQ / BT.2020) so
            // the display treats it as HDR. For Profile 7 this matches the
            // original base layer; for Profile 5 (single-layer ICtCp) there is
            // no true HDR10 base, so this is best-effort — colors may be off
            // because the pixel data is still ICtCp, not Rec.2020 PQ, but
            // forcing HDR10 metadata at least avoids an SDR fallback with
            // fully washed-out colors.
            val withColor = rewritten.buildUpon().setColorInfo(dvHdr10ColorInfoFor(format)).build()
            logDecoderFormat(withColor)
            if (!deferHdr10StaticFormat(withColor)) delegate.format(withColor)
        } else {
            logDecoderFormat(format)
            delegate.format(format)
        }
    }

    override fun sampleData(
        input: DataReader,
        length: Int,
        allowEndOfInput: Boolean
    ): Int = sampleData(input, length, allowEndOfInput, TrackOutput.SAMPLE_DATA_PART_MAIN)

    override fun sampleData(
        input: DataReader,
        length: Int,
        allowEndOfInput: Boolean,
        sampleDataPart: Int
    ): Int {
        if (mode == Mode.NORMAL || sampleDataPart != TrackOutput.SAMPLE_DATA_PART_MAIN) {
            // Do NOT flush a deferred format here. A non-MAIN part arriving
            // before the first MAIN sample would emit the format without its
            // HDR10 static metadata, defeating the deferral (field 2026-10-14:
            // flushed at 29.901, RPU read at 29.907 -> mid-stream change instead
            // of first-format). The format is emitted with metadata in
            // sampleMetadata before the sample is finalized, which preserves
            // ordering: SampleQueue associates the format at sampleMetadata
            // time, not sampleData time. [flushDeferredFormatUnmodified] is
            // already a no-op when deferredFormat is null; the gate makes the
            // intent explicit and prevents the deferral defeat.
            if (deferredFormat == null) {
                flushDeferredFormatUnmodified()
            }
            return delegate.sampleData(input, length, allowEndOfInput, sampleDataPart)
        }
        ensurePendingCapacity(pendingLen + length)
        val read = input.read(pendingBuf, pendingLen, length)
        if (read == C.RESULT_END_OF_INPUT) {
            if (allowEndOfInput) return C.RESULT_END_OF_INPUT
            throw EOFException()
        }
        if (read > 0) pendingLen += read
        return read
    }

    override fun sampleData(data: ParsableByteArray, length: Int): Unit =
        sampleData(data, length, TrackOutput.SAMPLE_DATA_PART_MAIN)

    override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
        if (mode == Mode.NORMAL || sampleDataPart != TrackOutput.SAMPLE_DATA_PART_MAIN) {
            // Same gate as the DataReader overload above, and for the same
            // reason: a non-MAIN part must not flush a format that is being
            // withheld for the first MAIN sample's HDR10 static metadata.
            if (deferredFormat == null) {
                flushDeferredFormatUnmodified()
            }
            delegate.sampleData(data, length, sampleDataPart)
            return
        }
        ensurePendingCapacity(pendingLen + length)
        data.readBytes(pendingBuf, pendingLen, length)
        pendingLen += length
    }

    override fun sampleMetadata(
        timeUs: Long,
        flags: Int,
        size: Int,
        offset: Int,
        cryptoData: TrackOutput.CryptoData?
    ) {
        if (mode == Mode.NORMAL || pendingLen == 0) {
            // No sample bytes to read an RPU out of, so a format withheld for its
            // metadata is emitted as it stands rather than never at all.
            flushDeferredFormatUnmodified()
            delegate.sampleMetadata(timeUs, flags, size, offset, cryptoData)
            return
        }
        val carrySize = offset.coerceIn(0, pendingLen)
        val sampleEnd = pendingLen - carrySize

        fun emit(dataLen: Int) {
            scratch.reset(pendingBuf, dataLen)
            delegate.sampleData(scratch, dataLen)
            delegate.sampleMetadata(timeUs, flags, dataLen, 0, cryptoData)
        }

        if (mode == Mode.SNIFFING) {
            val dvFound = when (framing) {
                NalFraming.ANNEX_B ->
                    DolbyVisionCompat.sampleHasDvNalsAnnexB(pendingBuf, sampleEnd)
                NalFraming.LENGTH_DELIMITED ->
                    DolbyVisionCompat.sampleHasDvNalsLengthDelimited(
                        pendingBuf, sampleEnd, nalLengthFieldLength
                    )
            }
            if (dvFound && (dvRewriteEnabled || convertTo81)) {
                // Note: this branch is only reachable for a track whose
                // container declared no Dolby Vision at all (codecs hvc1/hev1,
                // mime video/hevc), so the platform's Dolby Vision pipeline is
                // never engaged for it — passing the in-band RPU/EL NALs
                // through instead is what makes some decoders re-emit their
                // output format on every frame (black screen with audio). The
                // rewrite below (single-layer VPS/SPS + metadata dropped) is
                // what keeps such a track decodable.
                // What the RPU actually is decides the transform, not just the
                // log line it lands on (F3, spec 2026-11-27). A remux can declare
                // `hvc1` and carry a P5 RPU: P5 is single-layer ICtCp, so the 8.1
                // relabel is the green picture by construction (ICtCp interpreted
                // as Rec.2020 PQ) — it must be STRIPPED and colour-corrected on
                // the GPU instead. Until this read existed the sniff applied the
                // session's 8.1 transform to whatever it found, so a P5 remux took
                // the one route P5 must never take, with no GPU path engaged and
                // no line saying why.
                val libdoviProfile = DolbyVisionCompat.sampleDvProfileFromLibdovi(pendingBuf, sampleEnd)
                val sniffedP5 = libdoviProfile == 5
                mode = Mode.STRIPPING
                strippingTo81 = convertTo81 && !sniffedP5
                if (sniffedP5) {
                    // The track IS Profile 5 from here on, exactly as a declared
                    // one is — so the flag the strip arm sets from the codec is set
                    // from the sniff instead, and every later decision in this
                    // file reads one fact either way.
                    isP5Content = true
                    // The player turns this into one bounded rebuild with the
                    // raw-plane renderer in place (see onSniffedDvProfile).
                    onSniffedDvProfile?.invoke(libdoviProfile)
                }
                val action = when {
                    sniffedP5 -> "stripping to HDR10 (P5: no 8.1 relabel, GPU colour path)"
                    convertTo81 -> "converting to Profile 8.1"
                    else -> "stripping to HDR10"
                }
                // What the RPU actually is, according to the library that will
                // convert it. The sniff above only reads the NAL type byte, so a
                // report of "P7 -> 8.1 didn't render" needs this line to say
                // whether the file really is profile 7 (and so whether the
                // conversion, rather than the detection, is what to look at).
                // One JNI call, on the first sample of a track that is already
                // being rewritten; every later sample reuses the locked mode —
                // and since F3 that same read picks the transform above, so a
                // paste that shows "libdovi reads P5" here on a stripped track
                // is the remux branch with the GPU colour path engaged.
                val libdoviNote = when {
                    !DoviBridge.available -> "libdovi not in this build"
                    libdoviProfile > 0 -> "libdovi reads P$libdoviProfile"
                    else -> "libdovi parsed no RPU"
                }
                Log.i(
                    "PLAYER_DV",
                    "In-band Dolby Vision RPU detected (no dvcc marker, codecs=${currentCodecs ?: "?"}, $libdoviNote) — $action"
                )
                // This track's codec config was emitted untouched (it looked
                // like plain HEVC), so its VPS/SPS still declare the original
                // Dolby Vision structure. Rewrite them to single-layer HDR10
                // and re-emit the format now that in-band DV is confirmed — a
                // decoder that configured from a DV VPS but never receives RPUs
                // is exactly the stall that black-screens with audio.
                val fmt = lastFormat
                if (fmt != null && fmt.initializationData.isNotEmpty()) {
                    val rewrittenInit = rewriteInitData(fmt.initializationData)
                    if (rewrittenInit !== fmt.initializationData) {
                        Log.i(
                            "PLAYER_DV",
                            "Re-emitting format with rewritten single-layer HDR10 codec config " +
                                "(codecs=${fmt.codecs ?: "?"})"
                        )
                        // The codec string has to agree with the config the
                        // decoder is handed, exactly as on the declared-DV arm
                        // above: this sample's VPS/SPS really did change (the
                        // sniff only re-emits when they did), so leaving the old
                        // string is the "configures from one, fed the other" MTK
                        // stall - derived here, with the stream's own string as
                        // the fallback when the sets do not parse.
                        val reEmitted = fmt
                            .buildUpon()
                            .setInitializationData(rewrittenInit)
                            .setCodecs(
                                DolbyVisionCompat.hevcCodecFromInitData(rewrittenInit)
                                    ?: fmt.codecs
                            )
                            .build()
                        logDecoderFormat(reEmitted)
                        delegate.format(reEmitted)
                        // The decoder's format is the rewrite, so the step below
                        // that adds the RPU's static metadata has to build on it
                        // (and not re-arm the decoder with the DV codec config).
                        lastFormat = reEmitted
                    }
                }
                // Fall through and strip this very sample: samples that contain
                // DV NALs are never forwarded untouched to the decoder.
            } else if (dvFound) {
                // DV conversion is off for this session (DV = Off) — the sniff
                // only exists to find HDR10+ SEIs. A DV remux has nothing to
                // do here: forward it untouched and stop sniffing.
                mode = Mode.NORMAL
                sniffRemaining = 0
                emit(sampleEnd)
                if (carrySize > 0) System.arraycopy(pendingBuf, sampleEnd, pendingBuf, 0, carrySize)
                pendingLen = carrySize
                return
            } else {
                // No DV NALs in this sample. When HDR10+ stripping is enabled,
                // remove ST 2094-40 SEIs here too: plain-HDR10+ HEVC releases
                // (codecs hvc1/hev1, no DV at all) black-screen on HDR10+-
                // intolerant TVs the same way DV7 does on non-DV sets. Once an
                // HDR10+ SEI is seen, lock into stripping for the stream's life.
                if (stripHdr10Plus) {
                    val hdr10Cleaned = when (framing) {
                        NalFraming.ANNEX_B ->
                            DolbyVisionCompat.stripAnnexB(
                                pendingBuf, sampleEnd, stripDv = false, stripHdr10Plus = true
                            )
                        NalFraming.LENGTH_DELIMITED ->
                            DolbyVisionCompat.stripLengthDelimited(
                                pendingBuf, sampleEnd, nalLengthFieldLength,
                                stripDv = false, stripHdr10Plus = true
                            )
                    }
                    if (hdr10Cleaned >= 0) {
                        mode = Mode.STRIPPING
                        Log.i(
                            "PLAYER_DV",
                            "HDR10+ SEI detected on plain HEVC track (codecs=${currentCodecs ?: "?"}) — stripping to static HDR10"
                        )
                        emit(hdr10Cleaned)
                        if (carrySize > 0) System.arraycopy(pendingBuf, sampleEnd, pendingBuf, 0, carrySize)
                        pendingLen = carrySize
                        return
                    }
                }
                // Verified clean (or budget exhausted) — forward untouched.
                sniffRemaining--
                if (sniffRemaining <= 0) mode = Mode.NORMAL
                emit(sampleEnd)
                if (carrySize > 0) System.arraycopy(pendingBuf, sampleEnd, pendingBuf, 0, carrySize)
                pendingLen = carrySize
                return
            }
        }

        if (mode == Mode.STRIP_RPU_KEEP_DV) {
            // The keep-DV strip: the RPU (62) / EL (63) go, everything else
            // stays — every SEI NAL included, which is the difference from
            // [Mode.STRIP_NALS_ONLY] on the same stripper. Read as, in order:
            //
            //  - [stripDv] is the RPU/EL removal, the rule the reference
            //    player's `HevcDvRpuStripper` is named for (`layerId > 0`
            //    included).
            //  - [stripHdr10Plus] is the USER'S toggle, untouched: this arm does
            //    not decide HDR10+ policy, and the stream is still presented as
            //    Dolby Vision rather than as a static-HDR10 rewrite (which is
            //    why Strip All's two relabel arms force it on).
            //  - [declaredDv] stays false on purpose. That flag drops the
            //    declared-DV suffix SEI (40) outright, and this arm must keep
            //    it: the container still declares Dolby Vision, the decoder is
            //    the DV one, and the NAL is part of the signalling the
            //    reference player leaves alone. It is exactly the half of the
            //    2026-10-14 no-relabel trial that failed.
            //  - [rewriteParamSets] stays false: the codec config the decoder
            //    was handed is byte-identical, so the in-sample VPS/SPS must be
            //    too — rewriting them here is the mutating strip's contract, not
            //    this one's.
            //  - `kotlinOnly` is the app's own NAL surgery rather than libdovi's
            //    (Nuvio parity, and the only stripper whose SEI handling is
            //    per-message rather than per-NAL).
            //
            // The audits/log lines the other two paths emit are deliberately
            // NOT called here: they report parameter-set rewrites and suffix-SEI
            // drops that this path does not perform, and their own first-sample
            // line below says what actually happened to this sample.
            //
            // Read BEFORE the strip, while the RPU is still in the sample.
            provideHdr10StaticMetadata(sampleEnd)
            val firstSample = !stripReported
            val inventory =
                if (firstSample) DolbyVisionCompat.describeNals(pendingBuf, sampleEnd) else ""
            val accounting =
                if (firstSample) DolbyVisionCompat.SeiStripAccounting() else null
            val stripped = when (framing) {
                NalFraming.ANNEX_B ->
                    DolbyVisionCompat.stripAnnexB(
                        pendingBuf, sampleEnd,
                        stripDv = true, // RPU/EL only, like the reference
                        stripHdr10Plus = stripHdr10Plus,
                        kotlinOnly = true,
                        accounting = accounting
                    )
                NalFraming.LENGTH_DELIMITED ->
                    DolbyVisionCompat.stripLengthDelimited(
                        pendingBuf, sampleEnd, nalLengthFieldLength,
                        stripDv = true, // RPU/EL only, like the reference
                        stripHdr10Plus = stripHdr10Plus,
                        kotlinOnly = true,
                        accounting = accounting
                    )
            }
            if (firstSample) {
                stripReported = true
                Log.i(
                    "PLAYER_DV",
                    "stripRpuKeepDv: first sample (codecs=${currentCodecs ?: "?"}) " +
                        "modified=${stripped >= 0} nals=$inventory " +
                        "sei=${accounting?.summary()?.ifEmpty { "none" } ?: "none"} " +
                        "(DV SEI NALs kept, config untouched)"
                )
            }
            emit(if (stripped >= 0) stripped else sampleEnd)
            if (carrySize > 0) System.arraycopy(pendingBuf, sampleEnd, pendingBuf, 0, carrySize)
            pendingLen = carrySize
            return
        }

        if (mode == Mode.STRIP_NALS_ONLY) {
            // Before the removal below: the RPU's HDR10 static metadata is read
            // out of the sample while the RPU is still in it (see
            // [provideHdr10StaticMetadata]).
            provideHdr10StaticMetadata(sampleEnd)
            val firstSample = !stripReported
            val inventory =
                if (firstSample) DolbyVisionCompat.describeNals(pendingBuf, sampleEnd) else ""
            // Per-SEI accounting, first sample only - all later samples pass
            // null, so the steady state pays nothing for this.
            val accounting =
                if (firstSample) DolbyVisionCompat.SeiStripAccounting() else null
            // Fix A-D instrumentation, ahead of the strip: three read-only lines
            // so the field run attributes each fix on its own - the audit's own
            // instruction is per-fix logging, never one bundle. Pre-strip on
            // purpose: the stripper compacts this buffer in place, and the
            // question is what the container handed us.
            if (firstSample) {
                logFirstSampleAudits(
                    length = sampleEnd,
                    annexB = framing == NalFraming.ANNEX_B,
                    nalLengthFieldLength = nalLengthFieldLength,
                    // Fix 1: this mode DOES write the rewrite back into the
                    // sample, so the audit stops reporting the original sets as
                    // survivors.
                    rewritesInSampleParamSets = true,
                    dvSuffixSeiRuleActive = true
                )
            }
            // Removal plus Fix 1's in-band parameter-set agreement: the sample's
            // VPS/SPS are rewritten, not just the RPU/EL removed, because this
            // mode's codec config already carries the rewritten sets and the two
            // have to describe the same thing (the 2026-10-15 field file had
            // `vpsRewrite=rewritten(22)` in the csd with
            // `survivors=vps:rewriteLeftInSample` in the first sample - MTK
            // configured, took the first input frame and emitted 0-1 kbps).
            // The RPU/EL (stripDv) and the HDR10+ SEI
            // (stripHdr10Plus) are BOTH dropped, which is the combination the
            // field has: the old keep-the-RPU theory here — "a DV-flagged track
            // with no DV metadata stalls the decoder" — was only ever run
            // against the wrong codec string (arm A predates the SPS-derived
            // one), while the reference player's Always Strip DV plays this
            // chipset RPU-dropped with a correct codec string. The `dropRpuNal` arm
            // (RPU alone, HDR10+ SEI kept) is a different caller's config and
            // is not passed here.
            //
            // Two callers engage this mode: the Auto non-DV-display relabel
            // and the DV-hardware reroute in the strip branch, both of which
            // re-advertise the codec before their samples arrive here. The
            // stripping is identical for the two, so the log below names no
            // codec source — the format line above it says which ran. The
            // removal itself is the Kotlin parser's now (`kotlinOnly = true`):
            // libdovi's HDR10+ strip is coarse and drops a whole SEI NAL, which
            // on the 2026-10-14 field file took the HDR10 static metadata with
            // it and green-screened the picture — Nuvio never strips that NAL.
            // The Kotlin surgery keeps the NAL and removes only the HDR10+
            // message, and drops the enhancement layer by `layerId > 0` the way
            // Nuvio's HevcDvRpuStripper does. The log's "(via kotlin)" marker
            // below records which ran.
            // Both callers of this mode reached it from a container that
            // DECLARED Dolby Vision, which is what arms the suffix-SEI (40)
            // audit in the stripper (Fix A) - so this flag is passed as true on
            // both calls below. The in-band path never passes it, so its NAL 40
            // handling is unchanged.
            val stripped = when (framing) {
                NalFraming.ANNEX_B ->
                    DolbyVisionCompat.stripAnnexB(
                        pendingBuf, sampleEnd, stripDv = true, // drop RPU/EL, like the reference
                        stripHdr10Plus = true,
                        kotlinOnly = true,
                        accounting = accounting,
                        declaredDv = true,
                        // Fix 1: the csd this caller re-advertised carries the
                        // rewritten VPS/SPS, so the in-band ones must too.
                        rewriteParamSets = true
                    )
                NalFraming.LENGTH_DELIMITED ->
                    DolbyVisionCompat.stripLengthDelimited(
                        pendingBuf, sampleEnd, nalLengthFieldLength,
                        stripDv = true, // drop RPU/EL, like the reference
                        stripHdr10Plus = true,
                        kotlinOnly = true,
                        accounting = accounting,
                        declaredDv = true,
                        // Fix 1: the csd this caller re-advertised carries the
                        // rewritten VPS/SPS, so the in-band ones must too.
                        rewriteParamSets = true
                    )
            }
            if (firstSample) {
                stripReported = true
                // The old line asserted "HDR10+ SEI dropped" whether or not
                // anything was removed. This one reports what actually
                // happened: whether the sample was modified at all, and the
                // fate of each SEI NAL - dropped whole, surgically shrunk, or
                // forwarded bit-exact. That distinction is what says whether a
                // stall is the removal or the relabeled stream itself.
                Log.i(
                    "PLAYER_DV",
                    "NALS-strip: first sample (codecs=${currentCodecs ?: "?"}) " +
                        "modified=${stripped >= 0} nals=$inventory " +
                        "sei=${accounting?.summary()?.ifEmpty { "none" } ?: "none"}" +
                        // Which stripper produced these bytes: libdovi reports
                        // no per-NAL detail, so its entries are categories and
                        // the marker is what says so. Strip All is Kotlin
                        // (`kotlinOnly`), with real per-NAL sizes and actions.
                        if (accounting?.viaLibdovi == true) " (via libdovi)" else " (via kotlin)"
                )
            }
            // The parameter sets in the sample are the rewritten ones (Fix 1,
            // `rewriteParamSets` above): this mode is the sample-side half of
            // the relabel, whose codec config carries the rewritten VPS (see
            // relabelTargetFor), and a sample still carrying the original
            // DV-flagged sets contradicts that config. Nothing else about the
            // sample changes beyond the removal above.
            val outLen = if (stripped >= 0) stripped else sampleEnd
            emit(outLen)
            if (carrySize > 0) System.arraycopy(pendingBuf, sampleEnd, pendingBuf, 0, carrySize)
            pendingLen = carrySize
            return
        }

        val stats = DolbyVisionCompat.StripStats()
        // Inventory BEFORE the in-place transform so the log shows what the
        // decoder would have seen untouched.
        val inventory =
            if (!stripReported) DolbyVisionCompat.describeNals(pendingBuf, sampleEnd) else ""
        if (!stripReported) {
            // The same three audit lines on the mutating path, which is the one
            // that DOES rewrite the in-sample parameter sets: the playing in-band
            // file and a stalled declared-DV one then compare line for line,
            // which is what makes H12-H15 answerable from a field log. The
            // suffix-SEI rule (Fix F8) is armed on this call exactly when the
            // track declared Dolby Vision - the K83 / NORViNE file is the
            // declared-DV arrival at this mode - and stays off for the in-band
            // sniff, whose NAL 40 handling is byte-for-byte what it was.
            logFirstSampleAudits(
                length = sampleEnd,
                annexB = framing == NalFraming.ANNEX_B,
                nalLengthFieldLength = nalLengthFieldLength,
                rewritesInSampleParamSets = true,
                dvSuffixSeiRuleActive = mutatingStripDeclaredDv
            )
        }
        // Every rewrite this file performs — the plain strip to HDR10 AND the
        // Profile 8.1 conversion — outputs a single layer of static metadata,
        // so HDR10+ (ST 2094-40) SEI NALs are dropped unconditionally: keeping
        // them next to a DV RPU means two competing dynamic-metadata sets on a
        // stream that is now static HDR10, and HDR10+-intolerant TVs
        // black-screen on the SEIs just like on DV. The separate "Strip HDR10+"
        // toggle still governs plain-HDR10+ (non-DV) streams via the sniff path,
        // which is the only place the toggle is consulted now.
        val effectiveStripHdr10Plus = true
        if (!stripReported) {
            Log.i(
                "PLAYER_DV",
                "DV conversion — stripping HDR10+ SEI from samples (a rewritten stream " +
                    "carries static HDR10 either way, so the toggle is not consulted here)"
            )
        }
        // Same rule as the STRIP_NALS_ONLY branch above: read the RPU's HDR10
        // static metadata before the transform below rewrites or removes it.
        provideHdr10StaticMetadata(sampleEnd)
        val stripped = if (strippingTo81) {
            when (framing) {
                NalFraming.ANNEX_B ->
                    DolbyVisionCompat.transformAnnexBTo81(
                        pendingBuf, sampleEnd, stripHdr10Plus = effectiveStripHdr10Plus, stats = stats
                    )
                NalFraming.LENGTH_DELIMITED ->
                    DolbyVisionCompat.transformLengthDelimitedTo81(
                        pendingBuf, sampleEnd, nalLengthFieldLength,
                        stripHdr10Plus = effectiveStripHdr10Plus, stats = stats
                    )
            }
        } else {
            when (framing) {
                NalFraming.ANNEX_B ->
                    DolbyVisionCompat.transformAnnexB(
                        pendingBuf, sampleEnd, stripHdr10Plus = effectiveStripHdr10Plus, stats = stats,
                        // Fix F8: the same mutating rule the NAL-40 audit runs
                        // above, on the one track that declared Dolby Vision.
                        declaredDv = mutatingStripDeclaredDv
                    )
                NalFraming.LENGTH_DELIMITED ->
                    DolbyVisionCompat.transformLengthDelimited(
                        pendingBuf, sampleEnd, nalLengthFieldLength,
                        stripHdr10Plus = effectiveStripHdr10Plus, stats = stats,
                        declaredDv = mutatingStripDeclaredDv
                    )
            }
        }
        if (stripped >= 0 && !stripReported) {
            stripReported = true
            val vpsFail = stats.vpsRewriteFailedReason?.let { " vpsFail=$it" } ?: ""
            val spsFail = stats.spsRewriteFailedReason?.let { " spsFail=$it" } ?: ""
            Log.i(
                "PLAYER_DV",
                if (strippingTo81) {
                    "First 8.1-converted sample (codecs=${currentCodecs ?: "?"}) — " +
                        "RPU rewritten=${stats.rpuRewritten} EL=${stats.elBytes}B " +
                        "HDR10+SEI=${stats.hdr10PlusBytes}B vpsRewritten=${stats.vpsRewritten}$vpsFail " +
                        "initDataRewritten=$initDataRewritten spsRewritten=${stats.spsRewritten}$spsFail " +
                        "nals=$inventory"
                } else {
                    "First stripped sample (codecs=${currentCodecs ?: "?"}) — " +
                        "dropped RPU=${stats.rpuBytes}B EL=${stats.elBytes}B HDR10+SEI=${stats.hdr10PlusBytes}B " +
                        // Fix F8's own count, so a field log says whether the
                        // rule ran and matched anything here (0/0B with the rule
                        // armed is "ran, found none"; the SEI-INVENTORY line
                        // above is where a file's suffix SEIs are named either
                        // way).
                        "dvSei=${stats.dvVendorSeiNals}nal(s)/${stats.dvVendorSeiBytes}B " +
                        "vpsRewritten=${stats.vpsRewritten}$vpsFail initDataRewritten=$initDataRewritten " +
                        "spsRewritten=${stats.spsRewritten}$spsFail nals=$inventory"
                }
            )
        }
        emit(if (stripped >= 0) stripped else sampleEnd)

        if (carrySize > 0) System.arraycopy(pendingBuf, sampleEnd, pendingBuf, 0, carrySize)
        pendingLen = carrySize
    }

    /**
     * One line per audit fix for the first processed sample, read-only: the NAL
     * boundaries (Fix C), the SEI payload types this file actually carries (Fix
     * A/B), and the parameter sets against what the HDR10 rewrite would make of
     * them (Fix D).
     *
     * [rewritesInSampleParamSets] is whether the calling mode writes those
     * rewritten bytes into the stream (the mutating strip does; the relabel modes
     * deliberately do not - their codec config carries the rewrite), so a
     * difference between a stalled file's line and a playing file's line is
     * attributed to the mode instead of misread as a failed transform.
     *
     * [dvSuffixSeiRuleActive] says which side of the declared-DV suffix-SEI rule
     * this sample was processed by, so the two files' lines say whether NAL 40
     * was a candidate for removal at all.
     *
     * Diagnostic only, and it must never be able to break playback: a helper that
     * throws is logged and swallowed.
     */
    private fun logFirstSampleAudits(
        length: Int,
        annexB: Boolean,
        nalLengthFieldLength: Int,
        rewritesInSampleParamSets: Boolean,
        dvSuffixSeiRuleActive: Boolean
    ) {
        runCatching {
            Log.i(
                "PLAYER_DV",
                "NALS-bounds (Fix C): " +
                    DolbyVisionCompat.auditNalBounds(
                        pendingBuf, length, annexB, nalLengthFieldLength
                    )
            )
            Log.i(
                "PLAYER_DV",
                "SEI-INVENTORY (Fix A/B dvSuffixSeiRule=$dvSuffixSeiRuleActive): " +
                    DolbyVisionCompat.seiPayloadInventory(
                        pendingBuf, length, annexB, nalLengthFieldLength
                    )
            )
            Log.i(
                "PLAYER_DV",
                "PARAM-AUDIT (Fix D applied=$rewritesInSampleParamSets): " +
                    DolbyVisionCompat.auditParameterSets(
                        pendingBuf, length, annexB, nalLengthFieldLength,
                        rewriteApplied = rewritesInSampleParamSets
                    )
            )
        }.onFailure {
            Log.w("PLAYER_DV", "first-sample audit failed: ${it.message}")
        }
    }

    /** Rewrites codec-private VPS/SPS to single-layer HDR10, tracking whether
     * the config actually changed so the first-sample log reports it even for
     * containers whose samples carry no parameter sets (MP4/fMP4). */
    private fun rewriteInitData(initData: List<ByteArray>): List<ByteArray> {
        val rewritten = DolbyVisionCompat.rewriteInitDataVps(initData)
        if (rewritten !== initData) initDataRewritten = true
        return rewritten
    }

    private fun isPlainHevc(format: Format): Boolean {
        if (format.sampleMimeType == MimeTypes.VIDEO_H265) return true
        val codecs = format.codecs
        return !codecs.isNullOrBlank() && PLAIN_HEVC_CODEC.containsMatchIn(codecs.trim())
    }

    private fun ensurePendingCapacity(need: Int) {
        if (pendingBuf.size >= need) return
        var newSize = if (pendingBuf.isEmpty()) 16 * 1024 else pendingBuf.size
        while (newSize < need) newSize = newSize shl 1
        val copied = pendingBuf.size
        // Profiling hook only: the grow-only copy is counted so the field
        // paste can convict or acquit it before any copy removal is attempted.
        com.kennyb1201.kbstream.data.reporting.PlaybackHeapTrace.noteDvPendingCopy(newSize, copied)
        pendingBuf = pendingBuf.copyOf(newSize)
    }

    private fun nalLengthFieldLength(format: Format): Int {
        val csd = format.initializationData.firstOrNull() ?: return 4
        if (csd.size <= 21) return 4
        if (csd[0].toInt() != 1) return 4
        return (csd[21].toInt() and 0x03) + 1
    }

    private companion object {
        private val PLAIN_HEVC_CODEC = Regex("(?i)^(hvc1|hev1)\\.")
        private const val SNIFF_BUDGET_SAMPLES = 24
    }
}

/**
 * HDR10 color metadata (ST.2084 PQ / BT.2020, 10-bit) for every DV→HDR10 and
 * relabel path in this file.
 *
 * Declared DV tracks don't reliably carry a populated Format.colorInfo through
 * the wrapping extractor chain, and without KEY_COLOR_TRANSFER / STANDARD /
 * RANGE on the negotiated MediaFormat, some hardware decoders (MTK-class OMX
 * components in particular) accept 10-bit input samples but never emit an
 * output frame — black screen with audio still playing, indistinguishable from
 * the VPS-stall failure this file already guards against. Every rewrite branch
 * attaches it; the minimal relabel fallback knowingly ships without it, because
 * a degraded relabel still beats a native-DV black screen.
 *
 * The relabel path does NOT attach this value bare — it goes through
 * [dvHdr10ColorInfoFor], which layers the container's own [ColorInfo.hdrStaticInfo]
 * (ST 2086 mastering display colour volume / MaxCLL-MaxFALL) onto it.
 */
internal val DV_HDR10_COLOR_INFO: ColorInfo = ColorInfo.Builder()
    .setColorTransfer(C.COLOR_TRANSFER_ST2084)
    .setColorSpace(C.COLOR_SPACE_BT2020)
    .setColorRange(C.COLOR_RANGE_LIMITED)
    .setLumaBitdepth(10)
    .setChromaBitdepth(10)
    .build()

/**
 * The relabel's color info: [DV_HDR10_COLOR_INFO] with the source format's
 * HDR10 static metadata carried over when the container declared it, and the
 * bare forced value when it did not.
 *
 * The transfer / space / range / bitdepth are ours to force — they are the
 * values proven correct for a track re-advertised as plain HDR10 HEVC. The
 * static metadata is not: it is the stream's own ST 2086 mastering display
 * colour volume and content light level, and the reference config on this
 * chipset preserves the container's full colorInfo including it. Since the
 * 2026-10-11 field capture had every other visible parameter (RPU dropped,
 * SPS-derived hvc1.2.4.H150.B0, HDR10+ SEI stripped) matching it and still
 * stalled with zero decoder output, dropping the static metadata was the
 * remaining difference — a decoder that wants it can accept input and emit no
 * frame. `Format.buildUpon()` carries the field, but the relabel REPLACES the
 * whole color info, so it has to be re-attached explicitly here.
 */
internal fun dvHdr10ColorInfoFor(format: Format): ColorInfo {
    val static = format.colorInfo?.hdrStaticInfo
    if (static == null) return DV_HDR10_COLOR_INFO
    val base = DV_HDR10_COLOR_INFO
    return ColorInfo.Builder()
        .setColorTransfer(base.colorTransfer)
        .setColorSpace(base.colorSpace)
        .setColorRange(base.colorRange)
        .setLumaBitdepth(base.lumaBitdepth)
        .setChromaBitdepth(base.chromaBitdepth)
        .setHdrStaticInfo(static)
        .build()
}

/**
 * The static metadata record for the first RPU in a sample, or null when this
 * build has no libdovi, the sample carries no RPU, or that RPU carries no
 * Level 6 block — every one of which means "nothing to provide", never an
 * error: the strip path must run whether or not metadata can be recovered.
 *
 * [nalFormat] / [nalLengthFieldLength] are [DoviBridge]'s framing constants,
 * the same pair the strip itself is handed.
 */
internal fun staticInfoFromRpU(
    sample: ByteArray,
    length: Int,
    nalFormat: Int,
    nalLengthFieldLength: Int
): ByteArray? = dvLevel6From(
    DoviBridge.readHdr10StaticMetadata(sample, length, nalFormat, nalLengthFieldLength)
)?.let { hdr10StaticInfoBytes(it) }

/**
 * [DV_HDR10_COLOR_INFO] carrying [static] — the value this app attaches when the
 * RPU supplied the HDR10 static metadata and the container declared none (see
 * [DvHdr10StaticInfo]). The forced transfer/space/range/bitdepth are the same
 * ones [dvHdr10ColorInfoFor] uses; only the static metadata differs.
 */
internal fun dvHdr10ColorInfoWith(static: ByteArray): ColorInfo =
    ColorInfo.Builder()
        .setColorTransfer(DV_HDR10_COLOR_INFO.colorTransfer)
        .setColorSpace(DV_HDR10_COLOR_INFO.colorSpace)
        .setColorRange(DV_HDR10_COLOR_INFO.colorRange)
        .setLumaBitdepth(DV_HDR10_COLOR_INFO.lumaBitdepth)
        .setChromaBitdepth(DV_HDR10_COLOR_INFO.chromaBitdepth)
        .setHdrStaticInfo(static)
        .build()

/** Which relabel attempt produced the format a session will play. */
internal enum class RelabelAttempt { FULL, MINIMAL }

/** A relabeled format plus the attempt that built it, for the success log. */
internal class RelabelOutcome(val format: Format, val attempt: RelabelAttempt)

/** What the relabel is handed: the source format (or its rewritten form)
 * plus whether that rewrite happened, for the success log — and whether the
 * relabel itself is being skipped, which is the 2026-10-14 test (see
 * [relabelTargetFor]). */
internal class RelabelTarget(
    val format: Format,
    val vpsRewritten: Boolean,
    /**
     * The config rewrite's verdict on the SPS, for the field log — null when
     * the config carried no SPS to rewrite. The SPS is rewritten on this path
     * too (a DV-flagged config SPS puts the decoder into DV mode before the
     * first sample arrives; see [DolbyVisionCompat.rewriteRelabelInitData]),
     * and this is what says whether it landed.
     */
    val spsOutcome: DolbyVisionCompat.SpsRewriteOutcome? = null,
    /**
     * True when the whole relabel is skipped: [format] is the source format
     * exactly as it arrived, declared codec string included, and the caller
     * must not hand it to [relabelDvFormat].
     */
    val relabelSkipped: Boolean = false
)

/**
 * The relabel log's verdict on the codec config's VPS, for the field log.
 *
 * Three outcomes, not two, because `vpsRewritten=false` on its own cannot be
 * read as "the rewrite was skipped": a P8 track usually carries no VPS
 * extension at all, and a rewrite that threw is contained to the same value
 * (see [relabelTargetFor]). A log that called either of those "skipped(libdovi)"
 * would send a field run hunting for libdovi in a build that has it, or the
 * other way round — the 2026-10-13 capture is read off exactly this field.
 */
internal fun vpsRewriteOutcome(skippedForLibdovi: Boolean, rewritten: Boolean): String = when {
    skippedForLibdovi -> "skipped(libdovi)"
    rewritten -> "applied"
    else -> "not-needed"
}

/**
 * The relabel log's verdict on the codec config's SPS, beside [vpsRewriteOutcome].
 *
 * The field question this answers is the 2026-10-16 one: the config was handed
 * a rewritten VPS while its SPS still described Dolby Vision, so a capture has
 * to say whether the SPS rewrite ran (`applied`), was not needed because the
 * SPS already declared clean Main10 (`not-needed`), threw the original bytes
 * back (`failed(<reason>)`), or was never attempted because the whole config
 * rewrite was skipped (`skipped(libdovi)`) or carried no SPS (`absent`).
 * "not-needed" and "failed" are kept apart for the same reason [vpsRewriteOutcome]
 * keeps them apart: only one of the two is a bug in this parser.
 */
internal fun spsRewriteOutcome(
    skippedForLibdovi: Boolean,
    outcome: DolbyVisionCompat.SpsRewriteOutcome?
): String {
    if (skippedForLibdovi) return "skipped(libdovi)"
    return when (outcome) {
        null -> "absent"
        is DolbyVisionCompat.SpsRewriteOutcome.Rewritten -> "applied"
        is DolbyVisionCompat.SpsRewriteOutcome.NoDvExtension -> "not-needed"
        is DolbyVisionCompat.SpsRewriteOutcome.Failed -> "failed(" + outcome.reason + ")"
    }
}

/**
 * The relabel log's verdict on the codec-string relabel, for the field log.
 *
 * The 2026-10-14 field run read this field to tell which path ran: the declared
 * `dvhe.08.06` left on the format because libdovi did the strip and nothing
 * re-advertised the track, or the `hvc1` relabel this app has always shipped.
 * That bisect is over: the no-relabel arm field-failed (zero output on a
 * MediaTek DV decoder), no call site asks for the skip any more, and this
 * therefore reports "applied" on every stripping track. It stays a separate
 * field from `vpsRewrite` because the VPS skip is an independent decision that
 * already ran on its own (0.6.71).
 */
internal fun relabelOutcome(skippedForLibdovi: Boolean): String =
    if (skippedForLibdovi) "skipped(libdovi-test)" else "applied"

/**
 * The format the relabel is built from: [format] with the Dolby Vision VPS
 * rewritten to a clean single-layer parameter set in its codec private data.
 *
 * The relabel itself only re-advertises the track (codec string, mime, color
 * info) and leaves the codec config bit-exact, so a DV-flagged VPS rides on to
 * the decoder that way - and a decoder which configured from it then waits for
 * the RPUs the relabel drops, which is the zero-output stall this exists to
 * close. [DolbyVisionCompat.rewriteRelabelInitData] rewrites the codec config's
 * VPS AND its SPS (the config is parsed before any sample, so a DV-flagged SPS
 * there arms the same stall); the PPS and every sample stay byte-identical, and
 * the advertised codec string is derived from the ORIGINAL SPS before this runs
 * - see [relabelTargetFor]'s callers - because the rewritten SPS declares Main
 * tier while the container's may declare High.
 *
 * Every step is contained: a format that cannot be rebuilt is handed to the
 * relabel unchanged with `vpsRewritten=false`, exactly as before this existed,
 * rather than failing a load that must never fail.
 *
 * [skipVpsRewrite] is the Nuvio-parity arm: Nuvio's `stripRpuOnly` strips the
 * samples and leaves the codec config alone, and the reference transformer it is
 * modelled on does the same. The 2026-10-13 field run is why that matters —
 * libdovi stripped the RPU/EL/HDR10+ and the decoder rendered its first frame,
 * but the config's rewritten VPS on top of that strip produced a solid green
 * picture at 62 kbps. No call site takes it any more, because no relabel site
 * hands its samples to libdovi: both strip with the app's OWN parser
 * (`kotlinOnly` in [Mode.STRIP_NALS_ONLY]), and this rewrite is what closes that
 * parser's zero-output stall. Skipping it on either arm leaves a DV VPS on a
 * track whose RPUs are gone, which is the 2026-10-15 stall, so the rewrite is
 * unconditional at both relabel sites (the mutating strip and the in-band sniff
 * path keep it too). The parameter is retained - the same shape as [skipRelabel]
 * below, and a future caller may want the Nuvio arm - but nothing passes it.
 * Skipping it hands the caller the source format itself, which is what makes the
 * config byte-identical rather than "rebuilt with the same bytes".
 *
 * [skipRelabel] is the 2026-10-14 no-relabel test, and it is REMOVED: no call
 * site passes it any more (both pass `false`). It leaves the track declared, so
 * the declared `dvhe.08.06` stays on the format while the samples are stripped,
 * and that is the poisoned combination. It field-failed on the night of
 * 2026-10-14 (Fire TV Stick 4K Plus, P8 MKV, mode=3 Strip All): with the RPU
 * NALs stripped but the label kept, the MediaTek HEVC decoder stayed in Dolby
 * Vision mode waiting for RPUs that never arrive and produced no output frame
 * at all (`bitrateInKbps = 0`, watchdog, then the identical stall through the
 * surface reset + TextureView retry) — the "configure OK, zero output" failure
 * DolbyVisionCapability.kt documents. A strip-RPU stream MUST be relabeled to
 * `video/hevc` + hvc1 so the decoder leaves DV mode. The parameter and its
 * [RelabelTarget.relabelSkipped] verdict are retained — it still subsumes
 * [skipVpsRewrite] and hands the source format back untouched — but no caller
 * takes it, so the relabel log's `relabel=` field now always reports the
 * relabel as applied, never `skipped(libdovi-test)`.
 *
 * For the record, the retired trial was introduced as Nuvio parity, on the
 * reading that the reference never re-advertises a stripped track. Re-read
 * against NuvioTV `dev` on
 * 2026-10-14, that holds for one of its two paths, and the container picks
 * which:
 *
 *  - MKV: `DolbyVisionMatroskaTransformer.onDolbyVisionCodecString` returns
 *    null while `stripRpuOnly`, so the declared codec string survives the
 *    strip. This trial is the parity arm for MKV.
 *  - MP4 / fMP4 / TS: the wrapper's
 *    `NativeOptimizedVideoTrackOutput.format` re-advertises on `stripDvRpu` —
 *    `setSampleMimeType(MimeTypes.VIDEO_H265)` plus `stripDvCodecString`,
 *    which rewrites `dvhe|dvh1.N.M` to the LITERAL `hvc1.2.4.L153.B0` — while
 *    leaving `colorInfo` (its `hdrStaticInfo` included) and
 *    `initializationData` alone. Parity here is the relabel, not this trial.
 *
 * No arm of this app has ever handed the decoder that MP4 triple at once: this
 * one keeps `video/dolby-vision` + `dvhe.08.06` + the container's own color
 * info, and the relabel matches the mime but advertises an SPS-derived string
 * (`hvc1.2.4.H150.B0` in the 2026-10-11 capture, not the reference's literal)
 * and replaces the color info with the forced HDR10 set. So which container
 * the failing file is decides which arm is the parity arm, and
 * [logDecoderFormat]'s line is what says which Format actually reached the
 * decoder.
 */
internal fun relabelTargetFor(
    format: Format,
    rewriteConfig: (List<ByteArray>) -> DolbyVisionCompat.InitDataRewrite = {
        DolbyVisionCompat.rewriteRelabelInitData(it)
    },
    skipVpsRewrite: Boolean = false,
    skipRelabel: Boolean = false
): RelabelTarget {
    // One decision, not two flags that could ever disagree: a declared track
    // keeps its declared codec config.
    if (skipRelabel) return RelabelTarget(format, false, relabelSkipped = true)
    if (format.initializationData.isEmpty()) return RelabelTarget(format, false)
    if (skipVpsRewrite) {
        // Nuvio parity: the VPS/SPS/PPS stay byte-identical and only the samples
        // are stripped. The relabel still re-advertises the track as hvc1.
        return RelabelTarget(format, false)
    }
    val rewritten = runCatching { rewriteConfig(format.initializationData) }.getOrNull()
        ?: return RelabelTarget(format, false)
    if (rewritten.initData === format.initializationData) return RelabelTarget(format, false)
    val patched = runCatching {
        format.buildUpon().setInitializationData(rewritten.initData).build()
    }.getOrNull() ?: return RelabelTarget(format, false)
    return RelabelTarget(patched, rewritten.vpsRewritten, rewritten.spsOutcome)
}

/**
 * The minimal relabel: codec string and mime only — no badging label, no color
 * metadata. It is the fallback when the full relabel's construction throws, so
 * a degraded relabel still ships instead of falling back to native Dolby Vision
 * (which black-screens a non-DV sink).
 */
internal fun relabelDvMinimal(format: Format, rewriteCodec: String): Format {
    val builder = format.buildUpon().setCodecs(rewriteCodec)
    if (format.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION) {
        builder.setSampleMimeType(MimeTypes.VIDEO_H265)
    }
    return builder.build()
}

/**
 * The full relabel: the same codecs/mime as [relabelDvMinimal], plus the
 * declared DV codec kept on the label (so the UI can still badge the source
 * profile) and the forced HDR10 color info attached — with the source format's
 * hdrStaticInfo carried over when the container declared it (see
 * [dvHdr10ColorInfoFor]). The construction never touches samples, and the codec
 * config it is handed is whatever the caller prepared — see [relabelTargetFor],
 * which is where the relabel path's VPS rewrite happens.
 *
 * [applyColorInfo] is the color-info step, injectable so a unit test can drive
 * the throwing path this hardening exists for.
 */
internal fun relabelDvFull(
    format: Format,
    rewriteCodec: String,
    applyColorInfo: (Format.Builder) -> Format.Builder = {
        it.setColorInfo(dvHdr10ColorInfoFor(format))
    }
): Format {
    var builder = format.buildUpon().setCodecs(rewriteCodec)
    // Keep the declared DV codec on the label for badging.
    if (!format.codecs.isNullOrBlank()) {
        builder = builder.setLabel(format.codecs)
    }
    if (format.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION) {
        builder = builder.setSampleMimeType(MimeTypes.VIDEO_H265)
    }
    return applyColorInfo(builder.build().buildUpon()).build()
}

/**
 * Relabels a declared P4/P8 track as plain HEVC, stepwise.
 *
 * [relabelDvFull] first; if its construction throws, [relabelDvMinimal] is
 * retried, which both recovers the working relabel and identifies the throwing
 * step by which attempt succeeds. If both throw, nothing is relabeled and the
 * caller plays the stream unchanged — a relabel failure must never fail the
 * load.
 *
 * @return the relabeled format and the attempt that produced it, or null when
 * both attempts threw.
 */
internal fun relabelDvFormat(
    format: Format,
    rewriteCodec: String,
    applyColorInfo: (Format.Builder) -> Format.Builder = {
        it.setColorInfo(dvHdr10ColorInfoFor(format))
    },
    minimal: (Format, String) -> Format = { f, codec -> relabelDvMinimal(f, codec) },
    warn: (String, Throwable) -> Unit = { message, cause -> Log.w("PLAYER_DV", message, cause) }
): RelabelOutcome? {
    val full = runCatching { relabelDvFull(format, rewriteCodec, applyColorInfo) }
    if (full.isSuccess) return RelabelOutcome(full.getOrThrow(), RelabelAttempt.FULL)
    // Defensive: a failed Result's exceptionOrNull() is non-null by contract, so
    // this branch is unreachable in practice - but an early-return refactor above
    // must never be able to turn it into an NPE crash mid-playback. Failing safe
    // here means "play the stream unchanged", the same answer as both attempts
    // throwing.
    val fullFailure = full.exceptionOrNull() ?: run {
        warn(
            "DV relabel full failed with null exception (unexpected)",
            IllegalStateException("Result was failure but exceptionOrNull() was null")
        )
        return null
    }
    warn(
        "DV relabel full construction failed " +
            "(${fullFailure.javaClass.simpleName}: ${fullFailure.message}), " +
            "retrying minimal relabel",
        fullFailure
    )
    val minimalAttempt = runCatching { minimal(format, rewriteCodec) }
    if (minimalAttempt.isSuccess) {
        return RelabelOutcome(minimalAttempt.getOrThrow(), RelabelAttempt.MINIMAL)
    }
    // Same defensive guard as the full attempt above; see that comment.
    val minimalFailure = minimalAttempt.exceptionOrNull() ?: run {
        warn(
            "DV relabel minimal failed with null exception (unexpected)",
            IllegalStateException("Result was failure but exceptionOrNull() was null")
        )
        return null
    }
    warn(
        "DV relabel minimal construction failed " +
            "(${minimalFailure.javaClass.simpleName}: ${minimalFailure.message}) — " +
            "playing the stream unchanged instead of failing the load",
        minimalFailure
    )
    return null
}

