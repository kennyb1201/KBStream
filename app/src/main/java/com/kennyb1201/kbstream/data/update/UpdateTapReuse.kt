package com.kennyb1201.kbstream.data.update

import java.io.File
import java.security.MessageDigest

/**
 * The manual Install press's shortcut past the download (spec 2026-12-08).
 *
 * Field report: "now the android update prompt takes forever to show up" and
 * "i have to select update again for it to show up". The APK a background
 * download had already staged was deleted and fetched again by the tap, so the
 * prompt arrived only after a second full download - tens of megabytes on a TV
 * stick - and the second select, which found the file on disk, is the one that
 * looked instant.
 *
 * So the tap asks this first: is the file it is about to download already here,
 * under the name every stage writes (`kbstream-<versionName>-build<n>.apk`), and
 * is it byte-for-byte the one the offer named? A yes installs it; anything else
 * (a different build, a truncated file, a missing hash) returns null and the
 * download runs exactly as before. The hash is required rather than optional:
 * an APK that cannot be verified is not one to install, which is also why
 * [AppUpdater] fails closed when a release publishes no SHA-256.
 */
internal object UpdateTapReuse {

    /**
     * The staged APK for [versionCode] that [sha256] verifies, or null.
     *
     * Reads the file, so it is not cheap - it runs on a tap, once.
     */
    fun stagedFor(dir: File?, versionCode: Long, sha256: String?): File? {
        if (dir == null || versionCode <= 0L || sha256.isNullOrBlank()) return null
        val suffix = "-build$versionCode.apk"
        val candidate = dir.listFiles()
            ?.firstOrNull { it.isFile && it.name.endsWith(suffix) && it.length() > 0L }
            ?: return null
        return if (sha256Of(candidate).equals(sha256.trim(), ignoreCase = true)) {
            candidate
        } else {
            null
        }
    }

    /** The SHA-256 of [file] as lowercase hex, or "" when it cannot be read. */
    fun sha256Of(file: File): String = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrDefault("")
}
