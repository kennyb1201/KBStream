package com.kennyb1201.kbstream.data.debrid

import com.kennyb1201.kbstream.R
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
    val slotsTotal: Int? = null,
    /** G2: a raw expiry was present but unparseable; the line says unknown. */
    val expiryUnknown: Boolean = false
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

internal val TORBOX_KEY_REJECTED_LINE: String
    get() = TorBoxCopy.text(
        R.string.torbox_key_rejected,
        "TorBox: key rejected — check it on torbox.app → Account → API"
    )
internal val TORBOX_UNREACHABLE_LINE: String
    get() = TorBoxCopy.text(
        R.string.torbox_unreachable,
        "TorBox: couldn't check account status"
    )
internal val TORBOX_PREMIUM_RENEW_LINE: String
    get() = TorBoxCopy.text(
        R.string.torbox_premium_renew,
        "renew on torbox.app to keep Cached sources working."
    )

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
        val expiresRaw = (data["premium_expires_at"] as? JsonPrimitive)?.content
        val expires = parseTime(expiresRaw)
        val expiryUnknown = !expiresRaw.isNullOrBlank() &&
            !expiresRaw.trim().equals("null", ignoreCase = true) && expires == null
        val cooldown = parseTime((data["cooldown_until"] as? JsonPrimitive)?.content)
        fun longOf(vararg keys: String): Long? = keys.firstNotNullOfOrNull { key ->
            (data[key] as? JsonPrimitive)?.content?.trim()?.toLongOrNull()
                ?: (data["settings"] as? JsonObject)?.let { settings ->
                    (settings[key] as? JsonPrimitive)?.content?.trim()?.toLongOrNull()
                }
        }
        fun intOf(vararg keys: String): Int? = keys.firstNotNullOfOrNull { key ->
            (data[key] as? JsonPrimitive)?.content?.trim()?.toIntOrNull()
                ?: (data["settings"] as? JsonObject)?.let { settings ->
                    (settings[key] as? JsonPrimitive)?.content?.trim()?.toIntOrNull()
                }
        }
        fun nestedLong(section: String, vararg keys: String): Long? {
            val nested = data[section] as? JsonObject ?: return null
            return keys.firstNotNullOfOrNull { key ->
                (nested[key] as? JsonPrimitive)?.content?.trim()?.toLongOrNull()
            }
        }
        fun nestedInt(section: String, vararg keys: String): Int? {
            val nested = data[section] as? JsonObject ?: return null
            return keys.firstNotNullOfOrNull { key ->
                (nested[key] as? JsonPrimitive)?.content?.trim()?.toIntOrNull()
            }
        }
        return TorBoxAccount(
            plan = plan,
            isSubscribed = subscribed,
            premiumExpiresAt = expires,
            cooldownUntil = cooldown,
            storageUsed = longOf(
                "storage_used", "used_storage", "storage_used_bytes", "used_storage_bytes",
                "total_storage_used", "used_storage_size", "storage_usage"
            ) ?: nestedLong("storage", "used", "used_bytes", "usage"),
            storageTotal = longOf(
                "storage_total", "total_storage", "storage_total_bytes", "total_storage_bytes",
                "storage_limit", "max_storage"
            ) ?: nestedLong("storage", "total", "total_bytes", "limit", "capacity"),
            bandwidthUsed = longOf(
                "bandwidth_used", "used_bandwidth", "bandwidth_used_bytes", "used_bandwidth_bytes",
                "total_bandwidth_used", "bandwidth_usage"
            ) ?: nestedLong("bandwidth", "used", "used_bytes", "usage"),
            bandwidthTotal = longOf(
                "bandwidth_total", "total_bandwidth", "bandwidth_total_bytes", "total_bandwidth_bytes",
                "bandwidth_limit", "monthly_bandwidth", "max_bandwidth"
            ) ?: nestedLong("bandwidth", "total", "total_bytes", "limit", "monthly", "capacity"),
            slotsUsed = intOf(
                "slots_used", "used_slots", "total_slots_used", "active_slots",
                "current_slots", "concurrent_slots_used", "active_downloads"
            ) ?: nestedInt("slots", "used", "active"),
            slotsTotal = intOf(
                "slots_total", "total_slots", "slots_limit", "slot_limit", "max_slots",
                "max_concurrent_slots", "concurrent_slots", "total_concurrent_slots"
            ) ?: nestedInt("slots", "total", "limit", "max"),
            expiryUnknown = expiryUnknown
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
        runCatching {
            LocalDateTime.parse(text).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }.getOrNull()?.let { return it }
        return runCatching {
            LocalDateTime.parse(
                text,
                DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            ).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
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
        account.isSubscribed && (account.plan == null || account.plan == 0) ->
            TorBoxCopy.text(R.string.torbox_plan_premium, "Premium")
        account.plan == 1 -> TorBoxCopy.text(R.string.torbox_plan_essential, "Essential")
        account.plan == 2 -> TorBoxCopy.text(R.string.torbox_plan_pro, "Pro")
        account.plan == 3 -> TorBoxCopy.text(R.string.torbox_plan_standard, "Standard")
        account.plan == 0 -> TorBoxCopy.text(R.string.torbox_plan_free, "Free plan")
        else -> TorBoxCopy.text(R.string.torbox_plan_unknown, "unknown plan")
    }

    /**
     * G3: quota/plan refusals the cached account can answer before a write.
     * Null means the cached answer does not report a limit; the API still has
     * the last word. Nothing here is guessed from a missing field.
     */
    fun quotaRefusal(
        account: TorBoxAccount?,
        nowMs: Long = System.currentTimeMillis()
    ): String? {
        account ?: return null
        if (account.cooldownUntil != null && account.cooldownUntil > nowMs) {
            return "COOLDOWN_LIMIT"
        }
        val slotsUsed = account.slotsUsed
        val slotsTotal = account.slotsTotal
        if (slotsUsed != null && slotsTotal != null && slotsUsed >= slotsTotal) {
            return "SLOT_LIMIT"
        }
        val storageUsed = account.storageUsed
        val storageTotal = account.storageTotal
        if (storageUsed != null && storageTotal != null &&
            storageTotal > 0L && storageUsed >= storageTotal
        ) {
            return "STORAGE_FULL"
        }
        val bandwidthUsed = account.bandwidthUsed
        val bandwidthTotal = account.bandwidthTotal
        if (bandwidthUsed != null && bandwidthTotal != null &&
            bandwidthTotal > 0L && bandwidthUsed >= bandwidthTotal
        ) {
            return "BANDWIDTH_LIMIT"
        }
        return null
    }

    /** The short VERIFY answer, kept in the existing "Connected — <this>" row. */
    fun verifySummary(
        account: TorBoxAccount,
        zone: ZoneId = ZoneId.systemDefault(),
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val expires = account.premiumExpiresAt?.let { formatDate(it, zone) }
        val label = planLabel(account)
        return when {
            isPremium(account) && expires != null && isExpired(account, nowMs) ->
                TorBoxCopy.text(
                    R.string.torbox_verify_expired,
                    "$label expired $expires",
                    label,
                    expires
                )
            isPremium(account) && expires != null -> TorBoxCopy.text(
                R.string.torbox_verify_expires,
                "$label · expires $expires",
                label,
                expires
            )
            isPremium(account) && account.expiryUnknown -> TorBoxCopy.text(
                R.string.torbox_verify_expiry_unknown,
                "$label · expiry unknown",
                label
            )
            else -> label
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
        val renew = TORBOX_PREMIUM_RENEW_LINE
        var text = when {
            premium && date != null && expiresAt != null && expiresAt <= nowMs ->
                TorBoxCopy.text(
                    R.string.torbox_account_expired,
                    "TorBox: $label expired $date — $renew",
                    label,
                    date,
                    renew
                )
            premium && date != null && expiresAt != null &&
                expiresAt > nowMs && expiresAt - nowMs <= EXPIRING_MS ->
                TorBoxCopy.text(
                    R.string.torbox_account_expires_soon,
                    "TorBox: $label expires $date — $renew",
                    label,
                    date,
                    renew
                )
            premium && date != null -> TorBoxCopy.text(
                R.string.torbox_account_ok_expires,
                "TorBox: $label · expires $date · key OK",
                label,
                date
            )
            premium && account.expiryUnknown -> TorBoxCopy.text(
                R.string.torbox_account_ok_expiry_unknown,
                "TorBox: $label · expiry unknown · key OK",
                label
            )
            else -> TorBoxCopy.text(
                R.string.torbox_account_ok,
                "TorBox: $label · key OK",
                label
            )
        }
        // G1: usage beside plan/expiry, labelled as account usage.
        val usage = usageSummary(account)
        if (usage.isNotEmpty()) text += " · $usage"
        val cooldown = account.cooldownUntil
        if (cooldown != null && cooldown > nowMs) {
            val time = formatTime(cooldown, zone)
            text += TorBoxCopy.text(
                R.string.torbox_account_cooldown,
                " · cooling down until $time",
                time
            )
        }
        val age = nowMs - fetchedAtMs
        if (age > DAY_MS) {
            val days = (age / DAY_MS).coerceAtLeast(1L)
            text += if (days == 1L) {
                TorBoxCopy.text(
                    R.string.torbox_account_checked_one,
                    " · checked 1 day ago",
                    days
                )
            } else {
                TorBoxCopy.text(
                    R.string.torbox_account_checked_many,
                    " · checked $days days ago",
                    days
                )
            }
        }
        return text
    }

    fun usageSummary(account: TorBoxAccount): String {
        val parts = mutableListOf<String>()
        val unknown = TorBoxCopy.text(R.string.torbox_usage_unknown, "unknown")
        if (account.storageUsed != null || account.storageTotal != null) {
            val used = account.storageUsed?.let(::formatBytes) ?: unknown
            parts += account.storageTotal?.let { total ->
                val formatted = formatBytes(total)
                TorBoxCopy.text(
                    R.string.torbox_usage_storage_total,
                    "storage $used / $formatted",
                    used,
                    formatted
                )
            } ?: TorBoxCopy.text(
                R.string.torbox_usage_storage,
                "storage $used",
                used
            )
        }
        if (account.bandwidthUsed != null || account.bandwidthTotal != null) {
            val used = account.bandwidthUsed?.let(::formatBytes) ?: unknown
            parts += account.bandwidthTotal?.let { total ->
                val formatted = formatBytes(total)
                TorBoxCopy.text(
                    R.string.torbox_usage_bandwidth_total,
                    "bandwidth $used / $formatted",
                    used,
                    formatted
                )
            } ?: TorBoxCopy.text(
                R.string.torbox_usage_bandwidth,
                "bandwidth $used",
                used
            )
        }
        if (account.slotsUsed != null || account.slotsTotal != null) {
            val used = account.slotsUsed?.toString() ?: unknown
            parts += account.slotsTotal?.let { total ->
                TorBoxCopy.text(
                    R.string.torbox_usage_slots_total,
                    "slots $used / $total",
                    used,
                    total.toString()
                )
            } ?: TorBoxCopy.text(
                R.string.torbox_usage_slots,
                "slots $used",
                used
            )
        }
        return parts.joinToString(" · ")
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 0) return TorBoxCopy.text(R.string.torbox_usage_unknown, "unknown")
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
        val age = (nowMs - it.fetchedAtMs).coerceAtLeast(0L)
        if (age > DAY_MS) base
        else {
            val minutes = age / 60_000L
            val whenText = when {
                minutes < 1L -> TorBoxCopy.text(R.string.torbox_time_just_now, "just now")
                minutes < 60L -> TorBoxCopy.text(
                    R.string.torbox_time_minutes_ago,
                    "${minutes}m ago",
                    minutes
                )
                else -> TorBoxCopy.text(
                    R.string.torbox_time_hours_ago,
                    "${minutes / 60L}h ago",
                    minutes / 60L
                )
            }
            TorBoxCopy.text(
                R.string.torbox_account_last_checked,
                "$base · last checked $whenText",
                base,
                whenText
            )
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
        cached.account.slotsTotal?.toString().orEmpty(),
        if (cached.account.expiryUnknown) "1" else "0"
    ).joinToString("|")

    fun decodeCached(text: String?): CachedTorBoxAccount? {
        val parts = text?.split('|') ?: return null
        if (parts.size != 5 && parts.size != 11 && parts.size != 12) return null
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
            slotsTotal = opt(10)?.toIntOrNull(),
            expiryUnknown = opt(11) == "1"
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
