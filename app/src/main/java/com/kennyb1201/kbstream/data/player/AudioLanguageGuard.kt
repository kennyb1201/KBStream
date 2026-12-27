package com.kennyb1201.kbstream.data.player

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.domain.streamengine.StreamRanker
import java.util.concurrent.ConcurrentHashMap

/**
 * Shared ready-time language verdict and autoplay advance fences.
 *
 * Both engines call this, so a manual pick warns and never advances while an
 * autoplay pick may step past a source whose every audio track is known-wrong.
 */
object AudioLanguageGuard {
    const val AUTOPLAY = "autoplay"
    const val MANUAL = "manual"
    const val EXTRA_SOURCE_ORIGIN = "source_origin"

    /** Language advances have their own small budget, separate from error recovery. */
    const val LANGUAGE_ADVANCE_BUDGET = 3

    fun originOf(extra: String?): String =
        if (extra == AUTOPLAY) AUTOPLAY else MANUAL

    fun isAutoplay(origin: String): Boolean = origin == AUTOPLAY

    fun verdict(trackLanguages: List<String?>, preferred: String?): Boolean =
        LanguageMatch.knownWrongOnly(trackLanguages, preferred)

    /**
     * Remembering a source as worked waits for the audio verdict to pass: at
     * least one track is untagged (might be the wanted language) or matches the
     * preference. A blank preference has nothing to fail.
     */
    fun verdictPasses(trackLanguages: List<String?>, preferred: String?): Boolean {
        val want = LanguageMatch.canonical(preferred) ?: return true
        return trackLanguages.any { tag ->
            val have = LanguageMatch.canonical(tag)
            have == null || have == want
        }
    }

    fun onlyLabels(trackLanguages: List<String?>, context: Context? = null): String {
        val codes = trackLanguages
            .mapNotNull { LanguageMatch.canonical(it) }
            .distinct()
        val res = context?.let { AppLanguage.localizedContext(it) }
        if (res == null) {
            val names = codes.map { LanguageMatch.displayName(it) }
            return when (names.size) {
                0 -> "no tagged audio"
                1 -> "${names[0]} only"
                2 -> "${names[0]} and ${names[1]} only"
                else -> names.dropLast(1).joinToString(", ") + " and " + names.last() + " only"
            }
        }
        val locale = AppLanguage.displayLocale(res)
        val names = codes.map { code ->
            runCatching { java.util.Locale.forLanguageTag(code).getDisplayLanguage(locale) }
                .getOrNull()
                ?.takeIf { it.isNotBlank() && !it.equals(code, ignoreCase = true) }
                ?: LanguageMatch.displayName(code)
        }
        return when (names.size) {
            0 -> res.getString(R.string.streams_audio_no_tagged)
            1 -> res.getString(R.string.streams_audio_only_one, names[0])
            2 -> res.getString(R.string.streams_audio_only_two, names[0], names[1])
            else -> {
                val separator = res.getString(R.string.streams_failed_addons_separator)
                val joined = res.getString(
                    R.string.streams_failed_addons_pair,
                    names.dropLast(1).joinToString(separator),
                    names.last()
                )
                res.getString(R.string.streams_audio_only_many, joined)
            }
        }
    }

    fun noEnglishMessage(trackLanguages: List<String?>, context: Context? = null): String {
        val res = context?.let { AppLanguage.localizedContext(it) }
        if (res == null) {
            return "This source has no English audio (${onlyLabels(trackLanguages)})"
        }
        return res.getString(
            R.string.streams_audio_no_english,
            onlyLabels(trackLanguages, context)
        )
    }

    /**
     * Whether an autoplay source with the known-wrong verdict may be left for a
     * later candidate. Manual picks never advance; silent/foreign-declared rows
     * were already ranked low and never trigger this fence; a missing preference,
     * a late verdict, an excluded session or a spent language budget all stay.
     */
    fun shouldAdvance(
        origin: String,
        preferred: String?,
        knownWrong: Boolean,
        rowLanguageClass: Int,
        hasLaterHonestCandidate: Boolean,
        languageAdvancesUsed: Int,
        atStartOfPlayback: Boolean,
        excluded: Boolean = false,
        rememberedManualTrackMatchesActual: Boolean = false
    ): Boolean {
        if (origin != AUTOPLAY || !knownWrong) return false
        if (LanguageMatch.canonical(preferred) == null) return false
        if (rowLanguageClass < StreamRanker.LANG_DUB) return false
        if (!hasLaterHonestCandidate) return false
        if (languageAdvancesUsed >= LANGUAGE_ADVANCE_BUDGET) return false
        if (!atStartOfPlayback) return false
        if (excluded) return false
        if (rememberedManualTrackMatchesActual) return false
        return true
    }

    fun actualTags(trackLanguages: List<String?>): String =
        trackLanguages.joinToString(",") { LanguageMatch.canonical(it) ?: "untagged" }

    fun verdictTrace(
        origin: String,
        declaredEvidence: String,
        actual: List<String?>,
        preferred: String?,
        knownWrong: Boolean,
        probe: String,
        action: String,
        detail: String = ""
    ): String = buildString {
        append("audio-lang: origin=").append(origin)
        append(" declared=").append(declaredEvidence.ifBlank { "none" })
        append(" actual=[").append(actualTags(actual)).append("]")
        append(" want=").append(LanguageMatch.canonical(preferred) ?: "-")
        append(" verdict=").append(if (knownWrong) "known-wrong" else "ok")
        append(" probe=").append(probe)
        append(" action=").append(action)
        if (detail.isNotBlank()) append(" ").append(detail)
    }

    fun tracksTrace(
        tracks: String,
        chosen: String,
        seat: Int,
        reason: String,
        stored: String
    ): String = "audio-lang: tracks=[$tracks] chosen=$chosen seat=$seat reason=$reason" +
        if (stored.isNotBlank()) " stored=$stored" else ""

    fun probeCannotSayTrace(reason: String, host: String): String =
        "audio-lang: probe=cannot-say reason=$reason host=$host"

    fun hostOf(url: String?): String =
        runCatching { java.net.URI(url.orEmpty()).host }.getOrNull()?.takeIf { it.isNotBlank() } ?: "-"
}

/** Per-URL verdict cache so picker rows can carry a warning badge on re-open. */
object AudioLanguageVerdictCache {
    private val warnings = ConcurrentHashMap<String, String>()

    fun remember(url: String?, message: String) {
        val key = url?.trim().orEmpty()
        if (key.isNotEmpty()) warnings[key] = message
    }

    fun warningFor(url: String?): String? {
        val key = url?.trim().orEmpty()
        if (key.isEmpty()) return null
        return warnings[key]
    }

    fun clear() = warnings.clear()
}

/**
 * Learned language mismatch for one title + addon. Transport worked - the
 * release name lied - so this is kept separate from HostFailureMemory and
 * SourceAddonMemory's worked/failed outcomes and expires after 30 days.
 */
object AudioLanguageMismatchMemory {
    const val TTL_MS: Long = 30L * 24 * 60 * 60_000
    private const val TAG = "AUDIO_LANG_MEMORY"
    private const val PREFS = "kbstream_audio_language_mismatch"
    private const val KEY = "entries_v1"
    private val PREFS_FILE = PREFS

    private fun prefs(context: Context): SharedPreferences =
        Prefs.file(
            context.applicationContext,
            ProfileStorage.prefsName(context.applicationContext, PREFS_FILE)
        )

    fun remember(
        context: Context,
        titleKey: String?,
        addonName: String?,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val title = titleKey?.trim().orEmpty()
        val addon = addonName?.trim()?.lowercase().orEmpty()
        if (title.isEmpty() || addon.isEmpty()) return
        runCatching {
            val next = read(context) + ("$title|$addon" to nowMs)
            write(context, next, nowMs)
        }.onFailure { Log.w(TAG, "could not remember language mismatch: ${it.message}") }
    }

    fun isDemoted(
        context: Context,
        titleKey: String?,
        addonName: String?,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val title = titleKey?.trim().orEmpty()
        val addon = addonName?.trim()?.lowercase().orEmpty()
        if (title.isEmpty() || addon.isEmpty()) return false
        val at = read(context)["$title|$addon"] ?: return false
        return nowMs - at in 0..TTL_MS
    }

    fun clear(context: Context) {
        runCatching { prefs(context).edit().remove(KEY).apply() }
    }

    private fun read(context: Context): Map<String, Long> {
        val raw = prefs(context).getString(KEY, null) ?: return emptyMap()
        return runCatching {
            raw.lineSequence().mapNotNull { line ->
                val parts = line.split('|', limit = 3)
                if (parts.size < 3) null
                else (parts[0] + "|" + parts[1]) to (parts[2].toLongOrNull() ?: 0L)
            }.toMap()
        }.getOrDefault(emptyMap())
    }

    private fun write(
        context: Context,
        entries: Map<String, Long>,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val fresh = entries.filterValues { nowMs - it in 0..TTL_MS }.entries
            .sortedByDescending { it.value }
            .take(200)
        val raw = fresh.joinToString("\n") { "${it.key}|${it.value}" }
        prefs(context).edit().putString(KEY, raw).apply()
    }
}
