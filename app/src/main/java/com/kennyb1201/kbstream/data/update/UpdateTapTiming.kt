package com.kennyb1201.kbstream.data.update

/**
 * The one line an update attempt leaves behind (spec 2026-12-08).
 *
 * The field report that started this ("the prompt takes forever to show up")
 * could not be told apart from "the download was slow" or "the installer was
 * slow" without guesswork, because nothing measured the stages separately. This
 * formats the four of them - tap to download, the download, staged file to
 * session commit, commit to Android's own prompt - plus what was installed, so
 * the next slow prompt is attributable from a single log paste.
 *
 * A stage that never happened is "n/a", not 0ms: a reused staged APK has no
 * download, and saying it downloaded in 0ms would read as a suspiciously fast
 * one.
 */
internal object UpdateTapTiming {

    fun line(
        assetName: String,
        abi: String,
        sizeBytes: Long,
        tapToDownloadMs: Long,
        downloadMs: Long,
        stagedToCommitMs: Long,
        commitToPromptMs: Long
    ): String = buildString {
        append("update timing: ")
        append(assetName.ifBlank { "unknown asset" })
        append(" (")
        append(abi.ifBlank { "unknown abi" })
        append(", ")
        append(if (sizeBytes > 0L) "${sizeBytes / (1024 * 1024)} MB" else "size unknown")
        append(") tap->download ")
        append(ms(tapToDownloadMs))
        append(", download ")
        append(ms(downloadMs))
        append(", staged->commit ")
        append(ms(stagedToCommitMs))
        append(", commit->prompt ")
        append(ms(commitToPromptMs))
    }

    private fun ms(value: Long): String = if (value < 0L) "n/a" else "${value}ms"
}
