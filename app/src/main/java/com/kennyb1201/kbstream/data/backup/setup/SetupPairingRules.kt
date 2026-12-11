package com.kennyb1201.kbstream.data.backup.setup

import java.security.SecureRandom
import kotlin.random.Random

/**
 * The QR setup-transfer rules that have no Android in them (spec 2026-12-08).
 *
 * Why this file exists: a transfer between two devices is mostly a security
 * argument, and the argument is easier to check than to trust. The QR carries a
 * one-time code and which device to move to - never a setting, never a key,
 * never a token - and the payload never travels in the clear. The code itself
 * never travels at all: both ends prove they know it ([SetupWire]), agree on an
 * ephemeral ECDH secret, and seal the payload under a key that secret derives -
 * so a captured transfer stays unreadable even if the code is later guessed.
 * The code dies after five minutes, five wrong proofs or the first use,
 * whichever happens first.
 *
 * Kept apart from the socket, the NSD advert and the screens for the reason
 * [com.kennyb1201.kbstream.data.remote.RemoteRules] is: every rule a field test
 * can only see the end of - what the QR says, when a code stops working, what
 * the transferred bytes actually are - is pinned by a plain JVM test, and the
 * Android half only carries the bytes.
 *
 * No dependency on the remote channel's rules on purpose: this is a different
 * handshake with a different lifetime (a code is consumed by a payload, not by
 * a pairing) and sharing a constant would make one change silently move the
 * other.
 */
internal object SetupPairingRules {

    /** The URI the QR encodes: `kbstream://setup?code=…&device=…`. */
    const val SCHEME = "kbstream"
    const val HOST = "setup"

    /**
     * The code's alphabet.
     *
     * Unambiguous in both directions because the code is also read off a TV
     * screen and typed on a phone: no 0/O, 1/I/L, or 5/S confusion beyond the
     * pairs left (5 stays, S does not; 2 stays, Z does not).
     */
    private const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"

    /** Two groups of four: `K7QM-3XPD`. */
    const val GROUP_LENGTH = 4
    const val GROUPS = 2

    /** How long a displayed code may be used. */
    const val TTL_MS = 5L * 60L * 1000L

    /**
     * The wire this build speaks. Version 1 sent the code in the clear and is
     * refused (see [SetupWire]): there is no silent downgrade, because the
     * downgrade IS the hole.
     */
    const val WIRE_VERSION = SetupWire.VERSION

    /**
     * The NSD service type the new device advertises while its code is live.
     *
     * Its own type, not the remote channel's: a phone that is discovering the
     * setup channel must not list a TV that is only offering a D-pad.
     */
    const val SERVICE_TYPE = "_kbstream-setup._tcp"

    /** The first token on the wire, so a stray connection is refused cheaply. */
    const val WIRE_HELLO = SetupWire.HELLO

    /**
     * The NSD name the new device registers while its code is live.
     *
     * It carries the device id and nothing else, so the phone that scanned a QR
     * finds exactly that device on the network instead of guessing at a name a
     * viewer might have changed - or picking a different TV in the same house.
     */
    fun serviceNameFor(deviceId: String): String =
        "kbstream-setup-${deviceId.trim().take(40)}"

    /** The device id inside a resolved service name, or null when it is not one. */
    fun deviceIdFromServiceName(name: String?): String? {
        val text = name?.trim().orEmpty()
        val prefix = "kbstream-setup-"
        if (!text.startsWith(prefix)) return null
        return text.removePrefix(prefix).trim().takeIf { it.isNotEmpty() }
    }

    /**
     * Whether [host] names an address on the household network.
     *
     * Both ends are on the same Wi-Fi by construction, so this is defence in
     * depth: a resolved record that points at a public address is not the TV
     * the viewer just scanned, and the payload must not be offered to it.
     */
    fun isLanHost(host: String?): Boolean {
        val text = host?.trim()?.trim('[', ']').orEmpty()
        if (text.isEmpty()) return false
        if (!text.all { it.isDigit() || it == '.' }) return false
        val parts = text.split('.')
        if (parts.size != 4) return false
        val octets = parts.map { it.toIntOrNull()?.takeIf { value -> value in 0..255 } ?: return false }
        return when {
            octets[0] == 10 -> true
            octets[0] == 192 && octets[1] == 168 -> true
            octets[0] == 172 && octets[1] in 16..31 -> true
            octets[0] == 169 && octets[1] == 254 -> true
            else -> false
        }
    }

    /** Refuse a payload larger than this before allocating for it (8 MB). */
    const val MAX_PAYLOAD_CHARS = 8 * 1024 * 1024

    /** What the QR says: the one-time code and which device is being set up. */
    data class Request(val code: String, val deviceId: String)

    /**
     * A fresh code, formatted for a screen.
     *
     * Drawn from [SecureRandom]: [`Random.Default`] is a seeded PRNG, and the
     * code is the only secret that authorises a transfer. Tests pass their own
     * seeded source so the draw stays repeatable.
     */
    fun newCode(random: Random = SecureCodes): String {
        val raw = buildString(GROUP_LENGTH * GROUPS) {
            while (length < GROUP_LENGTH * GROUPS) {
                append(ALPHABET[random.nextInt(ALPHABET.length)])
            }
        }
        return raw.chunked(GROUP_LENGTH).joinToString("-")
    }

    /**
     * [raw] in its one spelling, or null when it cannot be a code.
     *
     * Case and separators are forgiven (a viewer typing `k7qm 3xpd` means the
     * same code); everything else is not, so a truncated paste fails here
     * rather than at a socket timeout.
     */
    fun normaliseCode(raw: String?): String? {
        val text = raw
            ?.trim()
            ?.uppercase()
            ?.replace("-", "")
            ?.replace(" ", "")
            ?: return null
        if (text.length != GROUP_LENGTH * GROUPS) return null
        if (!text.all { it in ALPHABET }) return null
        return text.chunked(GROUP_LENGTH).joinToString("-")
    }

    /** An issued-at of zero means "none issued", which is never live. */
    fun isExpired(issuedAtMs: Long, nowMs: Long): Boolean =
        issuedAtMs <= 0L || nowMs - issuedAtMs >= TTL_MS

    /** Milliseconds left on a code, clamped to zero. Drives the on-screen countdown. */
    fun remainingMs(issuedAtMs: Long, nowMs: Long): Long =
        (TTL_MS - (nowMs - issuedAtMs)).coerceIn(0L, TTL_MS)

    /**
     * Whether [offered] may use the code issued at [issuedAtMs].
     *
     * Expired is unusable even when it is the right code: a photograph of the
     * screen taken a minute ago must not move an account's setup an hour later.
     */
    fun codeAccepts(
        storedCode: String?,
        issuedAtMs: Long,
        nowMs: Long,
        offered: String?
    ): Boolean {
        val stored = normaliseCode(storedCode) ?: return false
        val candidate = normaliseCode(offered) ?: return false
        if (isExpired(issuedAtMs, nowMs)) return false
        return constantTimeEquals(stored, candidate)
    }

    /** The string the QR encodes. Nothing but the code and the device id. */
    fun uriFor(code: String, deviceId: String): String {
        val cleanCode = normaliseCode(code) ?: code.trim()
        return "$SCHEME://$HOST?code=${encode(cleanCode)}&device=${encode(deviceId.trim())}"
    }

    /**
     * Reads a QR (or a typed link) back into a [Request], or null.
     *
     * Strict on purpose: the scheme and host must be ours, and both parameters
     * must be present and well-formed. A link carrying anything else - a
     * settings blob, a token, an extra parameter - is not this protocol and is
     * refused rather than ignored, so a hostile QR cannot smuggle a field in.
     */
    fun parse(uri: String?): Request? {
        val text = uri?.trim().orEmpty()
        if (text.isEmpty()) return null
        val prefix = "$SCHEME://$HOST"
        if (!text.startsWith(prefix, ignoreCase = true)) return null
        val rest = text.substring(prefix.length)
        val query = when {
            rest.startsWith("?") -> rest.substring(1)
            rest.isEmpty() -> return null
            else -> return null
        }
        val fields = query.split('&')
            .filter { it.isNotEmpty() }
            .map { pair ->
                val index = pair.indexOf('=').takeIf { it > 0 } ?: return null
                decode(pair.substring(0, index)) to decode(pair.substring(index + 1))
            }
        val names = fields.map { it.first }
        if (names.any { it != "code" && it != "device" }) return null
        if (names.count { it == "code" } != 1 || names.count { it == "device" } != 1) return null
        val code = normaliseCode(fields.first { it.first == "code" }.second) ?: return null
        val device = fields.first { it.first == "device" }.second.trim()
        if (device.isEmpty() || device.length > 64) return null
        if (device.any { !it.isLetterOrDigit() && it != '-' && it != '_' }) return null
        return Request(code, device)
    }

    /** SecureRandom-backed code draws, with the repeatable test path kept separate. */
    private object SecureCodes : Random() {
        private val source = SecureRandom()

        override fun nextBits(bitCount: Int): Int =
            if (bitCount <= 0) 0 else source.nextInt() ushr (32 - bitCount)

        override fun nextInt(until: Int): Int = source.nextInt(until)
    }

    /**
     * What the new device reports once the payload has landed.
     *
     * Counts only: a summary screen is a screen, and a trace line is a log -
     * neither may carry a setting value, an add-on URL or a key name.
     */
    data class Counts(
        val addons: Int = 0,
        val settings: Int = 0,
        val titles: Int = 0,
        val markers: Int = 0
    )

    /**
     * The sessions a backup cannot carry, named rather than skipped.
     *
     * Every tracker login is an OAuth grant to THIS device, and every API key
     * is the account's own secret; the backup carries the watched marks and
     * settings those accounts produced, never the grant or the key. Listing
     * them is the difference between "setup done" and "setup done, reconnect
     * these". The Supabase account is first because a restore that skipped it
     * would read as a synced device when it is not one.
     */
    val PER_DEVICE_RECONNECTS = listOf(
        "the Supabase account",
        "Trakt",
        "Simkl",
        "BingeCat",
        "Kitsu",
        "MyAnimeList",
        "AniList",
        "MDBList",
        "TorBox"
    )

    /**
     * The one sentence the restore summary reads, counts first, debt last.
     *
     * "Complete" is only earned by a household export, which is the only one
     * that carries every profile; a profile export says so plainly instead of
     * claiming a whole-house restore it did not perform.
     */
    fun summary(
        counts: Counts,
        owed: List<String> = PER_DEVICE_RECONNECTS,
        household: Boolean = false
    ): String {
        val landed = buildList {
            add(plural(counts.addons, "add-on"))
            add(plural(counts.settings, "setting"))
            add(plural(counts.titles, "title"))
            add(plural(counts.markers, "watched marker"))
        }.joinToString(", ")
        val head = if (household) {
            "Household setup complete — $landed."
        } else {
            "Profile setup restored — $landed."
        }
        return if (owed.isEmpty()) {
            head
        } else {
            "$head Still to connect on this device: " + owed.joinToString(", ") + "."
        }
    }

    /**
     * The named way a transfer stops, each with the sentence the screen shows.
     *
     * One enum rather than a string per call site so a new failure cannot be
     * invented halfway down a socket: every message says what happened AND
     * whether anything changed, because "did it apply?" is the only question a
     * viewer has when a transfer fails.
     */
    enum class Failure(val message: String) {
        /** The code aged out before the payload arrived. */
        EXPIRED(
            "That setup code expired. Nothing was sent — show a fresh code on the new " +
                "device and scan again."
        ),

        /** Denied on the set-up device: the viewer said no, so nothing was sent. */
        DENIED("Setup denied. Nothing was sent and nothing changed."),

        /** The new device could not be reached at all. */
        WRONG_NETWORK(
            "The new device isn't answering on this network. Put both devices on " +
                "the same Wi-Fi and try again — nothing was sent."
        ),

        /** It answered and refused: its code is gone (expired or already used). */
        REFUSED(
            "The new device refused this code (it expired or was already used). " +
                "Show a fresh code and scan again — nothing was sent."
        ),

        /** The new device itself is offline, so no QR it shows can be honoured. */
        NO_NETWORK(
            "This device isn't on a network. Join Wi-Fi and show a fresh code — " +
                "nothing moved."
        ),

        /** The bytes arrived but would not open: bad key, or edited in flight. */
        UNREADABLE(
            "The setup data arrived but couldn't be read, so nothing changed. " +
                "Show a fresh code and try again."
        ),

        /** Larger than the link carries; the file export/import is the answer. */
        TOO_LARGE(
            "This backup is too large for the setup link. Use Export Backup and " +
                "Import Backup instead — nothing was sent."
        ),

        /** The other device speaks wire version 1 (or a newer one). */
        UPDATE_NEEDED(
            "The other device speaks an older setup format. Update KBStream on " +
                "both devices and show a fresh code — nothing was sent."
        ),

        /** The person holding the new device said no, or did not answer. */
        DENIED_BY_RECEIVER(
            "The new device declined this setup. Nothing changed on either " +
                "device and the code is now dead — show a fresh code to try again."
        ),

        /** Too many wrong codes were offered; the code is burned. */
        TOO_MANY_ATTEMPTS(
            "Too many wrong setup codes. That code is dead — show a fresh one " +
                "and nothing was sent."
        )
    }

    /** The sentence for a failure, from the wire's own name for it. */
    fun failureNamed(raw: String?): Failure =
        Failure.values().firstOrNull { it.name == raw?.trim()?.uppercase() }
            ?: Failure.UNREADABLE

    private fun plural(count: Int, noun: String): String =
        "$count $noun${if (count == 1) "" else "s"}"

    /** Percent-encoding for the two QR fields, so a device id cannot add a parameter. */
    private fun encode(value: String): String = buildString {
        value.toByteArray(Charsets.UTF_8).forEach { byte ->
            val c = byte.toInt() and 0xff
            val char = c.toChar()
            if (char.isLetterOrDigit() && c < 0x80 || char == '-' || char == '_' ||
                char == '.' || char == '~'
            ) {
                append(char)
            } else {
                append('%').append("%02X".format(c))
            }
        }
    }

    private fun decode(value: String): String {
        if (!value.contains('%') && !value.contains('+')) return value
        return runCatching {
            val bytes = java.io.ByteArrayOutputStream()
            var index = 0
            while (index < value.length) {
                val char = value[index]
                when {
                    char == '%' && index + 2 < value.length -> {
                        bytes.write(value.substring(index + 1, index + 3).toInt(16))
                        index += 3
                    }
                    char == '+' -> {
                        bytes.write(' '.code)
                        index++
                    }
                    else -> {
                        bytes.write(char.code)
                        index++
                    }
                }
            }
            String(bytes.toByteArray(), Charsets.UTF_8)
        }.getOrDefault(value)
    }

    /** Length-independent compare, so a probe cannot learn a code byte by byte. */
    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var diff = 0
        a.indices.forEach { index -> diff = diff or (a[index].code xor b[index].code) }
        return diff == 0
    }
}
