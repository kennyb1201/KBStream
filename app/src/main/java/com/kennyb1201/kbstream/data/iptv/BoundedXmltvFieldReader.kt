package com.kennyb1201.kbstream.data.iptv

import java.io.Reader

/**
 * B1: streaming character filter that bounds XMLTV text fields before the pull
 * parser materializes them. Ordinary fields under their cap pass through
 * unchanged; the remainder of a hostile field is consumed and discarded without
 * growing a String. Attributes are acknowledged by the parser itself and are
 * clipped separately by [XmltvImporter].
 *
 * B3: ordinary text outside capped fields (and capped-field spans without a
 * tag/entity boundary) copy whole chunk slices instead of calling per-char
 * accept logic, and tag names are compared against field caps without
 * allocating a String per tag.
 */
internal class BoundedXmltvFieldReader(
    private val delegate: Reader,
    private val caps: Map<String, Int>,
    private val onTruncated: () -> Unit
) : Reader() {

    private val chunk = CharArray(4096)
    private var chunkPos = 0
    private var chunkLen = 0
    private var eof = false

    private var inTag = false
    private var closingTag = false
    private var collectingName = false
    private var lastNonSpace = ' '
    private val tagName = StringBuilder(32)
    private var inFieldText = false
    private var fieldCap = 0
    private var fieldEmitted = 0
    private var fieldTruncated = false
    private var fieldName = ""
    private var suppressEntity = false

    override fun read(cbuf: CharArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        var out = 0
        while (out < len) {
            if (inTag) {
                if (!collectingName) {
                    val limit = minOf(len - out, chunkLen - chunkPos)
                    if (limit > 0) {
                        var gt = -1
                        var i = 0
                        while (i < limit) {
                            if (chunk[chunkPos + i] == '>') {
                                gt = i
                                break
                            }
                            i++
                        }
                        val take = if (gt >= 0) gt else limit
                        if (take > 0) {
                            var j = take - 1
                            while (j >= 0) {
                                val c = chunk[chunkPos + j]
                                if (!c.isWhitespace()) {
                                    lastNonSpace = c
                                    break
                                }
                                j--
                            }
                            System.arraycopy(chunk, chunkPos, cbuf, off + out, take)
                            chunkPos += take
                            out += take
                            continue
                        }
                    }
                }
                val raw = nextRaw()
                if (raw < 0) break
                acceptTagChar(raw.toChar())
                cbuf[off + out] = raw.toChar()
                out++
                continue
            }

            if (inFieldText && !suppressEntity) {
                val capRoom = fieldCap - fieldEmitted
                val space = len - out
                val avail = minOf(space, chunkLen - chunkPos, capRoom)
                if (avail > 0) {
                    // Stop at a nested tag or at an '&' close enough to the cap
                    // that it would need the entity-suppression rule.
                    var stop = avail
                    var i = 0
                    while (i < stop) {
                        if (chunk[chunkPos + i] == '<') {
                            stop = i
                            break
                        }
                        i++
                    }
                    val checkFrom = ((fieldCap - 16) - fieldEmitted).coerceAtLeast(0)
                    var k = checkFrom
                    while (k < stop) {
                        if (chunk[chunkPos + k] == '&') {
                            stop = k
                            break
                        }
                        k++
                    }
                    if (stop > 0) {
                        System.arraycopy(chunk, chunkPos, cbuf, off + out, stop)
                        chunkPos += stop
                        out += stop
                        fieldEmitted += stop
                        continue
                    }
                }
            } else if (!inFieldText && chunkPos < chunkLen) {
                val limit = minOf(len - out, chunkLen - chunkPos)
                if (limit > 0) {
                    var lt = -1
                    var i = 0
                    while (i < limit) {
                        if (chunk[chunkPos + i] == '<') {
                            lt = i
                            break
                        }
                        i++
                    }
                    if (lt < 0) {
                        System.arraycopy(chunk, chunkPos, cbuf, off + out, limit)
                        chunkPos += limit
                        out += limit
                        continue
                    }
                    if (lt > 0) {
                        System.arraycopy(chunk, chunkPos, cbuf, off + out, lt)
                        chunkPos += lt
                        out += lt
                        continue
                    }
                }
            }

            val raw = nextRaw()
            if (raw < 0) break
            if (accept(raw.toChar())) {
                cbuf[off + out] = raw.toChar()
                out++
            }
        }
        return if (out == 0) -1 else out
    }

    override fun close() = delegate.close()

    private fun nextRaw(): Int {
        if (chunkPos >= chunkLen) {
            if (eof) return -1
            chunkLen = delegate.read(chunk, 0, chunk.size)
            chunkPos = 0
            if (chunkLen <= 0) {
                eof = true
                chunkLen = 0
                return -1
            }
        }
        return chunk[chunkPos++].code
    }

    private fun accept(code: Int): Boolean {
        val char = code.toChar()
        if (inTag) return acceptTagChar(char)
        if (inFieldText && char != '<') return acceptFieldChar(char)
        if (char == '<') {
            inTag = true
            closingTag = false
            collectingName = true
            lastNonSpace = ' '
            tagName.setLength(0)
            inFieldText = false
        }
        return true
    }

    private fun acceptTagChar(char: Char): Boolean {
        if (collectingName) {
            when {
                char == '>' -> collectingName = false
                char == '/' && tagName.isEmpty() -> closingTag = true
                char.isWhitespace() || char == '/' -> collectingName = false
                tagName.length < 32 -> tagName.append(char.lowercaseChar())
            }
        }
        if (char == '>') {
            val wasSelfClosing = lastNonSpace == '/'
            inTag = false
            if (closingTag) {
                if (fieldName.isNotEmpty() && tagNameMatches(fieldName)) {
                    inFieldText = false
                    fieldCap = 0
                    fieldEmitted = 0
                    fieldTruncated = false
                    fieldName = ""
                } else if (fieldName.isNotEmpty() && !wasSelfClosing) {
                    inFieldText = true
                }
                return true
            }
            if (wasSelfClosing) {
                if (fieldName.isNotEmpty()) inFieldText = true
                return true
            }
            if (fieldName.isNotEmpty()) {
                inFieldText = true
                return true
            }
            beginCappedFieldIfAny()
            return true
        }
        if (!char.isWhitespace()) lastNonSpace = char
        return true
    }

    private fun tagNameMatches(name: String): Boolean {
        if (tagName.length != name.length) return false
        for (i in name.indices) {
            if (tagName[i] != name[i]) return false
        }
        return true
    }

    private fun beginCappedFieldIfAny() {
        for ((name, cap) in caps) {
            if (tagNameMatches(name)) {
                inFieldText = true
                fieldCap = cap
                fieldEmitted = 0
                fieldTruncated = false
                fieldName = name
                suppressEntity = false
                return
            }
        }
    }

    private fun acceptFieldChar(char: Char): Boolean {
        if (suppressEntity) {
            if (char == ';') suppressEntity = false
            return false
        }
        if (char == '&' && fieldEmitted >= fieldCap - 16) {
            // Do not cut an entity in half at the cap; drop the whole entity.
            suppressEntity = true
            markTruncated()
            return false
        }
        if (fieldEmitted < fieldCap) {
            fieldEmitted++
            return true
        }
        markTruncated()
        return false
    }

    private fun markTruncated() {
        if (!fieldTruncated) {
            fieldTruncated = true
            onTruncated()
        }
    }
}
