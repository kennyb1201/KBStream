package com.kennyb1201.kbstream.data.debrid

import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The account status fields KBStream shows (spec 2026-12-16, F3).
 *
 * Only fields that answer "what does this account have, and can it work right
 * now" are read. Identity fields (`email`, `base_email`, `auth_id`) in the same
 * `/user/me` response are deliberately never parsed, stored, logged or shown.
 */
internal data class TorBoxAccount(
    val plan: Int?,
    val isSubscribed: Boolean,
    /** Epoch millis, or null when TorBox sent no expiry. */
    val premiumExpiresAt: Long? = null,
    /** Epoch millis, or null when no cooldown is reported. */
    val cooldownUntil: Long? = null,
    /** G1 usage truth, null when the API did not report it. */
    val storageUsed: Long? = null,
    val storageTotal: Long? = null,
    val bandwidthUsed: Long? = null,
    val bandwidthTotal: Long? = null,
    val slotsUsed: Int? = null,
    val slotsTotal: Int? = null
)

/** One cached good answer, kept beside its key fingerprint and fetch time. */
internal data class CachedTorBoxAccount(
    val account: TorBoxAccount,
    val fetchedAtMs: Long
)

/** The outcome of one `/user/me` check, with the last good answer on failure. */
internal sealed interface TorBoxAccountResult {
    data class Ok(val account: TorBoxAccount, val fetchedAtMs: Long) : TorBoxAccountResult
    data class Rejected(val message: String = TORBOX_KEY_REJECTED_LINE) : TorBoxAccountResult
    data class Unreachable(val cached: CachedTorBoxAccount? = null) : TorBoxAccountResult
}

internal const val TORBOX_KEY_REJECTED_LINE =
    "TorBox: key rejected — check it on torbox.app → Account → API"
internal const val TORBOX_UNREACHABLE_LINE = "TorBox: couldn't check account status"
internal const val TORBOX_PREMIUM_RENEW_LINE =
    "renew on torbox.app to keep Cached sources working."

private const val DAY_MS = 24 * 60 * 60_000L
private const val EXPIRING_MS = 7 * DAY_MS

/**
 * Pure `/user/me` parsing and status-line formatting.
 *
 * Kept apart from the HTTP call so every copy state and the identity-field rule
 * are pinned by JVM tests.
 */
internal object TorBoxAccountRules {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val dateFormatter:
        DateTimeFormatter
        get() = DateTimeFormatter.ofPattern(
            "MMM d, yyyy",
            com.kennyb1201.kbstream.data.settings.AppLanguage.currentDisplayLocale()
        )
    private val timeFormatter:
        DateTimeFormatter
        get() = DateTimeFormatter.ofPattern(
            "MMM d, h:mm a",
            com.kennyb1201.kbstream.data.settings.AppLanguage.currentDisplayLocale()
        )

    /** Reads the documented envelope, or null when `data` is not an account object. */
    fun parse(body: String): TorBoxAccount? {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull() as? JsonObject
            ?: return null
        val data = root["data"] as? JsonObject ?: return null
        val plan = (data["plan"] as? JsonPrimitive)?.content?.trim()?.toIntOrNull()
        val subscribed = (data["is_subscribed"] as? JsonPrimitive)
            ?.content?.trim()?.equals("true", ignoreCase = true) == true
        val expires = parseTime((data["premium_expires_at"] as? JsonPrimitive)?.content)
        val cooldown = parseTime((data["cooldown_until"] as? JsonPrimitive)?.content)
        fun longOf(vararg keys: String): Long? = keys.firstNotNullOfOrNull { key ->
            (data[key] as? JsonPrimitive)?.content?.trim()?.toLongOrNull()
        }
        fun intOf(vararg keys: String): Int? = keys.firstNotNullOfOrNull { key ->
            (data[key] as? JsonPrimitive)?.content?.trim()?.toIntOrNull()
        }
        return TorBoxAccount(
            plan = plan,
            isSubscribed = subscribed,
            premiumExpiresAt = expires,
            cooldownUntil = cooldown,
            storageUsed = longOf("storage_used", "storage_used_bytes", "total_storage_used"),
            storageTotal = longOf("storage_total", "storage_total_bytes", "total_storage"),
            bandwidthUsed = longOf("bandwidth_used", "total_bandwidth_used"),
            bandwidthTotal = longOf("bandwidth_total", "total_bandwidth"),
            slotsUsed = intOf("total_slots_used", "slots_used", "active_slots"),
            slotsTotal = intOf("total_slots", "slots_total", "max_slots")
        )
    }

    /**
     * TorBox's timestamps arrive as ISO-8601 strings, and older fixtures use Unix
     * seconds or millis. Accept all three spellings; null or blank means absent.
     */
    private fun parseTime(raw: String?): Long? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text.equals("null", ignoreCase = true)) return null
        text.toLongOrNull()?.let { number ->
            return if (number < 10_000_000_000L) number * 1000L else number
        }
        runCatching { Instant.parse(text).toEpochMilli() }.getOrNull()?.let { return it }
        runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }.getOrNull()
            ?.let { return it }
        // G2: offset-less timestamps parse as local time or answer unknown,
        // never a fabricated epoch.
        return runCatching {
            LocalDateTime.parse(text).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }.getOrNull()
    }

    /** True when the account is Premium (plan 0 is the only documented Free tier). */
    fun isPremium(account: TorBoxAccount): Boolean =
        account.isSubscribed || (account.plan != null && account.plan > 0)

    fun isExpired(account: TorBoxAccount, nowMs: Long = System.currentTimeMillis()): Boolean {
        val expires = account.premiumExpiresAt ?: return false
        return isPremium(account) && expires <= nowMs
    }

    /** G2: distinct tiers stay distinct; unknown is never collapsed to Free. */
    fun planLabel(account: TorBoxAccount): String = when {
        account.isSubscribed && account.plan == null -> "Premium"
        account.plan == 0 -> "Free plan"
        account.plan == 1 -> "Essential"
        account.plan == 2 -> "Pro"
        account.plan == 3 -> "Standard"
        account.plan != null && account.plan > 0 -> "Premium plan ${account.plan}"
        else -> "unknown plan"
    }

    /** The short VERIFY answer, kept in the existing "Connected — <this>" row. */
    fun verifySummary(
        account: TorBoxAccount,
        zone: ZoneId = ZoneId.systemDefault(),
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val expires = account.premiumExpiresAt?.let { formatDate(it, zone) }
        return when {
            isPremium(account) && expires != null && isExpired(account, nowMs) ->
                "${planLabel(account)} expired $expires"
            isPremium(account) && expires != null ->
                "${planLabel(account)} · expires $expires"
            isPremium(account) -> planLabel(account)
            account.plan == 0 -> "Free plan"
            else -> "unknown plan"
        }
    }

    /** The exact Settings status line for a good cached/live answer. */
    fun line(
        account: TorBoxAccount,
        fetchedAtMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault()
    ): String {
        val expiresAt = account.premiumExpiresAt
        val date = expiresAt?.let { formatDate(it, zone) }
        val premium = isPremium(account)
        val label = planLabel(account)
        var text = when {
            premium && date != null && expiresAt != null && expiresAt <= nowMs ->
                "TorBox: $label expired $date — $TORBOX_PREMIUM_RENEW_LINE"
            premium && date != null && expiresAt != null &&
                expiresAt > nowMs && expiresAt - nowMs <= EXPIRING_MS ->
                "TorBox: $label expires $date — $TORBOX_PREMIUM_RENEW_LINE"
            premium && date != null ->
                "TorBox: $label · expires $date · key OK"
            premium -> "TorBox: $label · key OK"
            account.plan == 0 -> "TorBox: Free plan · key OK"
            else -> "TorBox: unknown plan · key OK"
        }
        // G1: usage beside plan/expiry, labelled as account usage.
        val usage = usageSummary(account)
        if (usage.isNotEmpty()) text += " · $usage"
        val cooldown = account.cooldownUntil
        if (cooldown != null && cooldown > nowMs) {
            text += " · cooling down until ${formatTime(cooldown, zone)}"
        }
        val age = nowMs - fetchedAtMs
        if (age > DAY_MS) {
            val days = (age / DAY_MS).coerceAtLeast(1L)
            val unit = if (days == 1L) "day" else "days"
            text += " · checked $days $unit ago"
        }
        return text
    }

    fun usageSummary(account: TorBoxAccount): String {
        val parts = mutableListOf<String>()
        account.storageUsed?.let { used ->
            parts += "storage ${formatBytes(used)}" +
                (account.storageTotal?.let { " / ${formatBytes(it)}" } ?: "")
        }
        account.bandwidthUsed?.let { used ->
            parts += "bandwidth ${formatBytes(used)}" +
                (account.bandwidthTotal?.let { " / ${formatBytes(it)}" } ?: "")
        }
        account.slotsUsed?.let { used ->
            parts += "slots $used" + (account.slotsTotal?.let { " / $it" } ?: "")
        }
        return parts.joinToString(" · ")
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 0) return "unknown"
        val gb = bytes / (1024.0 * 1024.0 * 1024.0)
        return when {
            gb >= 1.0 -> String.format(java.util.Locale.US, "%.1f GB", gb)
            bytes >= 1024L * 1024L ->
                String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
            bytes >= 1024L -> String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0)
            else -> "$bytes B"
        }
    }

    /** The line for an unreachable check: cached good line first, otherwise copy. */
    fun failureLine(
        cached: CachedTorBoxAccount?,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault()
    ): String = cached?.let {
        // G2: a failed check ages the key-OK claim visibly, even inside 24h.
        val base = line(it.account, it.fetchedAtMs, nowMs, zone)
        if (base.contains("checked ")) base
        else {
            val age = (nowMs - it.fetchedAtMs).coerceAtLeast(0L)
            val minutes = age / 60_000L
            val whenText = when {
                minutes < 1L -> "just now"
                minutes < 60L -> "${minutes}m ago"
                else -> "${minutes / 60L}h ago"
            }
            "$base · last checked $whenText"
        }
    } ?: TORBOX_UNREACHABLE_LINE

    /** A compact local cache value. No identity field is ever written here. */
    fun encodeCached(cached: CachedTorBoxAccount): String = listOf(
        cached.account.plan?.toString().orEmpty(),
        if (cached.account.isSubscribed) "1" else "0",
        cached.account.premiumExpiresAt?.toString().orEmpty(),
        cached.account.cooldownUntil?.toString().orEmpty(),
        cached.fetchedAtMs.toString(),
        cached.account.storageUsed?.toString().orEmpty(),
        cached.account.storageTotal?.toString().orEmpty(),
        cached.account.bandwidthUsed?.toString().orEmpty(),
        cached.account.bandwidthTotal?.toString().orEmpty(),
        cached.account.slotsUsed?.toString().orEmpty(),
        cached.account.slotsTotal?.toString().orEmpty()
    ).joinToString("|")

    fun decodeCached(text: String?): CachedTorBoxAccount? {
        val parts = text?.split('|') ?: return null
        if (parts.size != 5 && parts.size != 11) return null
        val fetchedAt = parts[4].toLongOrNull() ?: return null
        fun opt(index: Int): String? = parts.getOrNull(index)?.takeIf { it.isNotEmpty() }
        val account = TorBoxAccount(
            plan = parts[0].toIntOrNull(),
            isSubscribed = parts[1] == "1",
            premiumExpiresAt = parts[2].toLongOrNull(),
            cooldownUntil = parts[3].toLongOrNull(),
            storageUsed = opt(5)?.toLongOrNull(),
            storageTotal = opt(6)?.toLongOrNull(),
            bandwidthUsed = opt(7)?.toLongOrNull(),
            bandwidthTotal = opt(8)?.toLongOrNull(),
            slotsUsed = opt(9)?.toIntOrNull(),
            slotsTotal = opt(10)?.toIntOrNull()
        )
        return CachedTorBoxAccount(account, fetchedAt)
    }

    /** `torbox.account ...`, counts/states only. */
    fun diagnosticLine(
        account: TorBoxAccount?,
        check: String,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val planWord = when {
            account == null -> "unknown"
            isPremium(account) -> "premium"
            account.plan == 0 -> "free"
            else -> "unknown"
        }
        val expires = account?.premiumExpiresAt
        val expiresInDays = when {
            expires == null || expires <= nowMs -> "-"
            else -> {
                val days = ((expires - nowMs + DAY_MS - 1) / DAY_MS).coerceAtLeast(1L)
                days.toString()
            }
        }
        val cooldown = if (account?.cooldownUntil?.let { it > nowMs } == true) "1" else "0"
        return "torbox.account plan=$planWord expires_in_days=$expiresInDays " +
            "cooldown=$cooldown check=$check"
    }

    private fun formatDate(millis: Long, zone: ZoneId): String =
        dateFormatter.format(Instant.ofEpochMilli(millis).atZone(zone))

    private fun formatTime(millis: Long, zone: ZoneId): String =
        timeFormatter.format(Instant.ofEpochMilli(millis).atZone(zone))
}
