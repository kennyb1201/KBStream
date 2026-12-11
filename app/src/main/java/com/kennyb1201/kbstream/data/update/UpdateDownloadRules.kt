package com.kennyb1201.kbstream.data.update

/**
 * The rules around a sideload update's file: where it is written, how much room
 * it needs, and what the viewer is told when the room is not there.
 *
 * Pure on purpose. The download itself lives in `AppUpdater` and cannot be run
 * here, but these three answers must be the same on every path that fetches an
 * APK (the press and the background worker), and a phone that fills up is a
 * field case: an update is ~45-90 MB, the installer then copies it again, and a
 * box with 8 GB of storage carrying an EPG can have neither.
 */
object UpdateDownloadRules {

    /**
     * The suffix a download carries until its hash matches.
     *
     * [com.kennyb1201.kbstream.data.update.AppUpdater.stagedApk] only accepts
     * `.apk`, so a half-written file can never be mistaken for a staged update
     * and retried forever.
     */
    const val PART_SUFFIX = ".part"

    /** Room kept free beyond the download and the installer's copy. */
    const val SPACE_MARGIN_BYTES = 24L * 1024 * 1024

    /**
     * Bytes the device must have free for a download of [apkBytes].
     *
     * Twice the APK (the staged file plus the installer's session copy) and the
     * margin above.
     */
    fun requiredBytes(apkBytes: Long): Long =
        if (apkBytes <= 0L) 0L else apkBytes * 2 + SPACE_MARGIN_BYTES

    /** True when [usableBytes] covers [apkBytes]; unknown size never blocks. */
    fun hasRoom(usableBytes: Long, apkBytes: Long): Boolean =
        apkBytes <= 0L || usableBytes >= requiredBytes(apkBytes)

    /**
     * What the viewer is told when there is no room: the number of MB to free,
     * not a byte count, and the next action.
     */
    fun spaceMessage(usableBytes: Long, apkBytes: Long): String {
        val shortfall = (requiredBytes(apkBytes) - usableBytes).coerceAtLeast(0L)
        val megabytes = ((shortfall + MIB - 1) / MIB).coerceAtLeast(1L)
        return "Not enough space to download the update - free $megabytes MB, then press Update again."
    }

    private const val MIB = 1024L * 1024L
}
