package com.kennyb1201.kbstream.data.update

/**
 * Which APK a release should hand this device (spec 2026-12-08, F3).
 *
 * Releases used to carry one APK with both ARM ABIs' native code in it, so every
 * box downloaded and stored the libraries it would never load. The feed now
 * publishes one APK per ABI plus a universal fallback, and the choice is made
 * here - pure, so the table can be tested without a package manager:
 *
 *  - the device's OWN ABI order decides (`Build.SUPPORTED_ABIS` is most-preferred
 *    first), so an arm64 box on a release that also ships v7a takes arm64;
 *  - an ABI the device cannot run is never chosen, whatever the release
 *    contains - a v7a-only stick must not be handed an arm64 APK it cannot
 *    install;
 *  - the universal APK is the fallback for a device whose ABI the release does
 *    not name (an emulator, a new ABI), and for a release that never had
 *    per-ABI assets at all;
 *  - nothing picks an asset the release does not list.
 */
internal data class UpdateApkAsset(
    val name: String,
    /** `arm64-v8a`, `armeabi-v7a`, or [UpdateAssetSelection.UNIVERSAL]. */
    val abi: String?,
    val sha256: String? = null,
    val sizeBytes: Long = -1L
)

internal object UpdateAssetSelection {

    /** The `abi` value metadata.json gives the APK that carries every ABI. */
    const val UNIVERSAL = "universal"

    /**
     * The asset to download for [supportedAbis] (the device's list, preferred
     * first), or null when this release lists nothing matching - in which case
     * the caller keeps its existing single-APK choice.
     */
    fun pick(supportedAbis: List<String>, assets: List<UpdateApkAsset>): UpdateApkAsset? {
        if (assets.isEmpty()) return null
        val perAbi = assets.filter { !it.abi.isNullOrBlank() && it.abi != UNIVERSAL }
        for (abi in supportedAbis) {
            val match = perAbi.firstOrNull { it.abi == abi }
            if (match != null) return match
        }
        return assets.firstOrNull { it.abi == UNIVERSAL }
    }
}
