package com.kennyb1201.kbstream.ui.player

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

/**
 * One place for every subtitle byte read, decode, unpack and validation rule.
 *
 * Batch E (2026-12-23):
 * - every body has a stated cap before it is read into memory;
 * - text is decoded from its BOM, a declared charset, or a heuristic - never
 *   the platform charset;
 * - gzip/zip payloads are unpacked (bounded) where supported, and anything
 *   that is not a drawable subtitle is refused before it can become a cache
 *   file or an attached track.
 */
internal object SubtitlePayload {

    /** Stated byte cap for one subtitle download / cache entry. */
    const val MAX_SUBTITLE_BYTES = 8 * 1024 * 1024

    /** Stated byte cap for OpenSubtitles JSON responses. */
    const val MAX_API_BYTES = 2 * 1024 * 1024

    /**
     * Reads [input] until EOF, returning null the moment the body exceeds
     * [maxBytes]. The caller owns and closes [input].
     */
    fun readBounded(input: InputStream, maxBytes: Int = MAX_SUBTITLE_BYTES): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    /**
     * Decodes subtitle bytes by BOM, declared charset, then heuristic
     * (UTF-16 without BOM, strict UTF-8, Windows-1252 fallback).
     */
    fun decodeText(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val bom = when {
            bytes.size >= 3 &&
                bytes[0] == 0xEF.toByte() &&
                bytes[1] == 0xBB.toByte() &&
                bytes[2] == 0xBF.toByte() -> Charsets.UTF_8 to 3
            bytes.size >= 2 &&
                bytes[0] == 0xFF.toByte() &&
                bytes[1] == 0xFE.toByte() -> Charsets.UTF_16LE to 2
            bytes.size >= 2 &&
                bytes[0] == 0xFE.toByte() &&
                bytes[1] == 0xFF.toByte() -> Charsets.UTF_16BE to 2
            else -> null
        }
        if (bom != null) {
            return String(bytes, bom.second, bytes.size - bom.second, bom.first)
                .removePrefix("\uFEFF")
        }

        declaredCharset(bytes)?.let { charset ->
            val decoded = runCatching {
                String(bytes, charset).removePrefix("\uFEFF")
            }.getOrNull()
            if (decoded != null) return decoded
        }

        detectUtf16WithoutBom(bytes)?.let { charset ->
            return String(bytes, charset).removePrefix("\uFEFF")
        }

        val strictUtf8 = runCatching {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
                .removePrefix("\uFEFF")
        }.getOrNull()
        if (strictUtf8 != null) return strictUtf8

        val legacy = runCatching { Charset.forName("windows-1252") }
            .getOrElse { Charsets.ISO_8859_1 }
        return String(bytes, legacy).removePrefix("\uFEFF")
    }

    /**
     * Unpacks a gzip or zip payload, bounded by [maxBytes]. Returns null when
     * the archive is malformed or would exceed the cap. Uncompressed bytes
     * pass through unchanged.
     */
    fun unpack(bytes: ByteArray, maxBytes: Int = MAX_SUBTITLE_BYTES): ByteArray? {
        if (isGzip(bytes)) {
            return runCatching {
                GZIPInputStream(ByteArrayInputStream(bytes)).use { input ->
                    readBounded(input, maxBytes)
                }
            }.getOrNull()
        }
        if (isZip(bytes)) {
            return runCatching {
                ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                    var fallback: ByteArray? = null
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        if (entry.isDirectory) continue
                        val entryBytes = readBounded(zip, maxBytes) ?: return@use null
                        val name = entry.name.lowercase(Locale.US)
                        if (name.endsWith(".srt") ||
                            name.endsWith(".vtt") ||
                            name.endsWith(".ass") ||
                            name.endsWith(".ssa")
                        ) {
                            return@use entryBytes
                        }
                        if (fallback == null) fallback = entryBytes
                    }
                    fallback
                }
            }.getOrNull()
        }
        return bytes
    }

    /**
     * Full validation for a downloaded/cached subtitle payload. Returns the
     * decoded text when it is a drawable subtitle, else null. This refuses
     * HTML error pages, malformed archives, binary junk and empty cue sets.
     */
    fun validate(bytes: ByteArray, assRenderable: Boolean = true): String? {
        if (bytes.isEmpty() || bytes.size > MAX_SUBTITLE_BYTES) return null
        val unpacked = unpack(bytes) ?: return null
        if (unpacked.isEmpty() || unpacked.size > MAX_SUBTITLE_BYTES) return null
        val text = decodeText(unpacked)
        if (!SubtitleSearchHelper.looksLikeSubtitle(text)) return null
        if (!SubtitleSearchHelper.isUsableSubtitleBody(text, assRenderable)) return null
        return text
    }

    private fun isGzip(bytes: ByteArray): Boolean =
        bytes.size >= 2 &&
            bytes[0] == 0x1F.toByte() &&
            bytes[1] == 0x8B.toByte()

    private fun isZip(bytes: ByteArray): Boolean =
        bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte() &&
            (bytes[2] == 0x03.toByte() ||
                bytes[2] == 0x05.toByte() ||
                bytes[2] == 0x07.toByte()) &&
            (bytes[3] == 0x04.toByte() ||
                bytes[3] == 0x06.toByte() ||
                bytes[3] == 0x08.toByte())

    private fun declaredCharset(bytes: ByteArray): Charset? {
        val size = minOf(bytes.size, 4096)
        val sample = String(bytes, 0, size, Charsets.ISO_8859_1)
        val name = Regex("(?i)charset\\s*=\\s*[\"']?([A-Za-z0-9._:-]+)")
            .find(sample)?.groupValues?.getOrNull(1)
            ?: Regex("(?i)encoding\\s*=\\s*[\"']([A-Za-z0-9._:-]+)[\"']")
                .find(sample)?.groupValues?.getOrNull(1)
            ?: Regex("(?i)@charset\\s+[\"']([A-Za-z0-9._:-]+)[\"']")
                .find(sample)?.groupValues?.getOrNull(1)
            ?: return null
        return runCatching { Charset.forName(name.trim()) }.getOrNull()
    }

    private fun detectUtf16WithoutBom(bytes: ByteArray): Charset? {
        if (bytes.size < 4) return null
        val pairs = minOf(bytes.size / 2, 2048)
        var evenZero = 0
        var oddZero = 0
        for (i in 0 until pairs) {
            if (bytes[i * 2] == 0.toByte()) evenZero++
            if (bytes[i * 2 + 1] == 0.toByte()) oddZero++
        }
        if (oddZero > pairs / 4 && evenZero < pairs / 10) return Charsets.UTF_16LE
        if (evenZero > pairs / 4 && oddZero < pairs / 10) return Charsets.UTF_16BE
        return null
    }
}
