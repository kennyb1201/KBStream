package com.kennyb1201.kbstream.data.download

import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.debrid.TorBoxCloudPicker

/**
 * Whether the Download action may be offered for one source row, and if not,
 * why - the whole of spec §5 as a pure decision, so the gate matrix is a unit
 * test rather than a device pass.
 *
 * The distinction the result draws is deliberate and is the spec's own: a LIVE
 * row is [Hidden] outright (there is no download of a stream with no end, and
 * offering a greyed-out action would only invite the question), while a
 * protected row is [Disabled] with its reason printed, so a viewer who wonders
 * why their title has no download can read the answer instead of guessing.
 */
sealed interface DownloadGate {

    /**
     * The action is offered. [needsResolve] says the row carries a torrent hash
     * rather than a URL, so the download must go through the same resolve path a
     * stream press uses (TorBox) before anything can be enqueued.
     */
    data class Allowed(val needsResolve: Boolean) : DownloadGate

    /** No action anywhere: a live channel has no end, so it has no download. */
    object Hidden : DownloadGate

    /** Shown, greyed, with [reason] - the DRM case, and only it. */
    data class Disabled(val reason: String) : DownloadGate

    /** Shown as "Connect to download" and inert: enqueueing needs the network. */
    object Offline : DownloadGate
}

object DownloadGates {

    /** The DRM copy, kept here so the row's menu and the gate cannot drift. */
    val DRM_REASON: String get() = DownloadText.legacyDrmReason()

    /** What an offline press says. Playback of what is already downloaded is the offline path. */
    val CONNECT_TO_DOWNLOAD: String get() = DownloadText.legacyOffline()

    /**
     * The decision for one row.
     *
     * @param stream the picked row, or null when the caller has no row at all
     *   (a live channel's Detail page, which must show nothing).
     * @param isLiveChannel the player's own live signal - the `parentType ==
     *   "channel"` test the launch carries, so "live" means here exactly what it
     *   means to playback.
     * @param online whether the device has usable connectivity right now. A
     *   download needs it both to resolve and to fetch, so an offline press is
     *   refused rather than queued: the offline path is playing what is already
     *   here (spec §5).
     */
    fun evaluate(
        stream: Stream?,
        isLiveChannel: Boolean,
        online: Boolean,
        kidsProfile: Boolean = false,
        // Batch I4: a remembered/painted row that cannot be downloaded never
        // grows an offer: wrong episode, known-bad class, or a row with no
        // playable file behind it.
        wrongEpisode: Boolean = false,
        knownBad: Boolean = false
    ): DownloadGate {
        if (isLiveChannel || stream == null) return DownloadGate.Hidden
        // SourcePicker Batch B: download is never offered on a kids profile.
        if (kidsProfile) return DownloadGate.Hidden
        // Batch I4 gates: blank rows, external links and refused shape rows
        // have no file to enqueue.
        if (wrongEpisode || knownBad) return DownloadGate.Hidden
        if (stream.externalTargetUrl != null) return DownloadGate.Hidden
        // E1: an add-on-supplied cloud scheme URL was never issued by this app,
        // so it never downloads anything from the viewer's account.
        if (TorBoxCloudPicker.isCloudRow(stream) &&
            (!TorBoxCloudPicker.isIssuedRef(stream.url) ||
                !TorBoxCloudPicker.isIssuedRow(stream))
        ) {
            return DownloadGate.Hidden
        }
        if (stream.url.isNullOrBlank() && stream.infoHash.isNullOrBlank()) {
            return DownloadGate.Hidden
        }
        if (!stream.drm?.licenseUrl.isNullOrBlank()) {
            return DownloadGate.Disabled(DRM_REASON)
        }
        if (!online) return DownloadGate.Offline
        return DownloadGate.Allowed(needsResolve = needsResolve(stream))
    }

    /**
     * Whether this row is a hash-only row that must be resolved first.
     *
     * Deliberately the same two-field test
     * [com.kennyb1201.kbstream.data.debrid.TorBoxResolve.isUnresolved] applies,
     * written out here rather than called, because this object is pure and the
     * resolver's is a suspend-capable class that reaches the network and the
     * prefs. A row with a URL is playable; a row with only an infohash is not.
     * The two are pinned together by a test so they cannot drift apart.
     */
    fun needsResolve(stream: Stream): Boolean =
        // A TorBox cloud row carries a reference in its URL rather than a link
        // (see TorBoxCloudPicker), so it needs the same resolve step - and it
        // resolves through the same TorBoxResolve.playableStream. Without this
        // the downloader would fetch `kbstream-torbox-cloud://…` as if it were
        // an address.
        TorBoxCloudPicker.isCloudRow(stream) ||
            (stream.url.isNullOrBlank() && !stream.infoHash.isNullOrBlank())

    /**
     * Whether the row may be enqueued at all, hash rows included - the resolve
     * itself happens in the manager, and its failure is the row's failure.
     */
    fun isAllowed(gate: DownloadGate): Boolean = gate is DownloadGate.Allowed
}
