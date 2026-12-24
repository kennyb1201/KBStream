package com.kennyb1201.kbstream.data.settings

import android.content.Context
import android.content.res.Configuration
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whole-app language selector rules.
 *
 * Auto is the hard default and must stay byte-identical to the pre-selector
 * app: English interface, metadata from the existing preferred-audio/device
 * fallback, English browse filter, English rails and ranking, US region.
 * English explicit matches Auto except metadata no longer follows a
 * non-English audio preference. Every other explicit language drives metadata,
 * artwork, browse filtering, feed/trending language, ranking language and UI
 * locale together, while audio/subtitle overrides stay untouched.
 *
 * The pure helpers here are the single source for the contract tests and for
 * TmdbLanguage, TmdbRepository and the Settings selectors.
 */
object AppLanguage {
    const val AUTO = ""

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var pendingFocusKey: String? = null

    private val localeArrival = MutableStateFlow(0L)

    /** E5: ticked when a synced language/region arrives, so the UI repaints live. */
    val localeArrivals: StateFlow<Long> = localeArrival.asStateFlow()

    fun noteSyncedLocaleChange() {
        localeArrival.value = localeArrival.value + 1
    }

    /** Configured once by MainApplication for display-format helpers. */
    fun configure(context: Context) {
        appContext = context.applicationContext
    }

    /** The application context configured at startup, for resource-backed helpers. */
    fun configuredContext(): Context? = appContext

    enum class UiCoverage { FULL, PARTIAL, ENGLISH_FALLBACK }

    data class Option(
        val code: String,
        val label: String,
        val englishName: String,
        val coverage: UiCoverage
    )

    val OPTIONS: List<Option> = listOf(
        Option(AUTO, "Auto", "Auto", UiCoverage.FULL),
        Option("en", "English", "English", UiCoverage.FULL),
        Option("es", "Español", "Spanish", UiCoverage.FULL),
        Option("fr", "Français", "French", UiCoverage.ENGLISH_FALLBACK),
        Option("de", "Deutsch", "German", UiCoverage.FULL),
        Option("ja", "日本語", "Japanese", UiCoverage.FULL),
        Option("ko", "한국어", "Korean", UiCoverage.ENGLISH_FALLBACK),
        Option("zh-Hans", "中文", "Chinese (Simplified)", UiCoverage.ENGLISH_FALLBACK),
        Option("pt", "Português", "Portuguese", UiCoverage.ENGLISH_FALLBACK),
        Option("it", "Italiano", "Italian", UiCoverage.ENGLISH_FALLBACK),
        Option("ru", "Русский", "Russian", UiCoverage.ENGLISH_FALLBACK)
    )

    /** Picker rows in the same order as [OPTIONS]; label is the own-name. */
    val PICKER_OPTIONS: List<Pair<String, String>> = OPTIONS.map { it.label to it.code }

    data class Resolved(
        val explicitTag: String,
        val metadataTag: String,
        val uiTag: String,
        val preferredContentTag: String,
        val browseFilter: String?
    )

    data class SeededDefaults(
        val audio: String?,
        val subtitle: String?,
        val seeded: Boolean
    )

    /** Returns a supported 2-letter code, or [AUTO] for Auto/unknown values. */
    fun normalize(code: String?): String {
        val clean = code?.trim().orEmpty()
        if (clean.isEmpty() || clean.equals("auto", ignoreCase = true)) return AUTO
        val canonical = LanguageCodes.canonicalCode(clean) ?: return AUTO
        return if (OPTIONS.any { it.code == canonical }) canonical else AUTO
    }

    fun option(code: String?): Option {
        val normalized = normalize(code)
        return OPTIONS.first { it.code == normalized }
    }

    fun label(code: String?): String = option(code).label

    fun englishName(code: String?): String = option(code).englishName

    fun uiCoverage(code: String?): UiCoverage = option(code).coverage

    /** Language named in the relabeled "Only show [language] titles" switch. */
    fun filterLanguageName(code: String?): String {
        val normalized = normalize(code)
        return if (normalized.isEmpty()) "English" else option(normalized).englishName
    }

    /**
     * Resolve the language family for one profile from its stored values.
     *
     * Auto metadata keeps the legacy chain: preferred audio, then device
     * locale, then English. Auto content/browse/rankers stay English. Explicit
     * English returns "en" everywhere and ignores the audio preference.
     */
    fun resolved(
        explicitCode: String?,
        audioPreference: String?,
        deviceTag: String?,
        browseEnglishOnly: Boolean
    ): Resolved {
        val explicit = normalize(explicitCode)
        val audio = audioPreference?.trim().orEmpty()
        val device = deviceTag?.trim().orEmpty().ifBlank { "en" }
        val spec = LanguageCodes.byCode(explicit)
        val metadata = if (explicit.isNotEmpty()) {
            spec?.tmdbMetadata ?: explicit
        } else {
            audio.ifEmpty { device }
        }
        val content = if (explicit.isNotEmpty()) explicit else "en"
        val browse = if (browseEnglishOnly) (spec?.tmdbOriginal ?: content) else null
        return Resolved(
            explicitTag = explicit,
            metadataTag = metadata,
            uiTag = content,
            preferredContentTag = content,
            browseFilter = browse
        )
    }

    /**
     * One-time audio/subtitle seeding rule.
     *
     * Only the first explicit pick (when the seeding flag has never been set)
     * may fill an Auto audio/subtitle choice. A deliberate choice is never
     * overwritten, and a later language change never re-seeds.
     */
    fun seedDefaults(
        explicitBefore: String?,
        explicitAfter: String?,
        alreadySeeded: Boolean,
        audioPreference: String?,
        subtitlePreference: String?
    ): SeededDefaults {
        val before = normalize(explicitBefore)
        val after = normalize(explicitAfter)
        if (alreadySeeded || after.isEmpty()) {
            return SeededDefaults(null, null, alreadySeeded)
        }
        // An explicit value that predates the flag is already the first pick:
        // do not seed on a later change.
        if (before.isNotEmpty()) return SeededDefaults(null, null, true)
        val audio = if (audioPreference.isNullOrBlank()) after else null
        val subtitle = if (subtitlePreference.isNullOrBlank()) after else null
        return SeededDefaults(audio, subtitle, seeded = true)
    }

    fun selected(context: Context): String = normalize(AppPreferences.getAppLanguage(context))

    fun resolved(context: Context): Resolved = resolved(
        explicitCode = selected(context),
        audioPreference = AppPreferences.getPreferredAudioLanguage(context),
        deviceTag = Locale.getDefault().toLanguageTag(),
        browseEnglishOnly = AppPreferences.getBrowseEnglishOnly(context)
    )

    fun metadataLanguageTag(context: Context): String = resolved(context).metadataTag

    fun uiLanguageTag(context: Context): String = resolved(context).uiTag

    fun preferredContentLanguage(context: Context): String = resolved(context).preferredContentTag

    /**
     * Browse original-language filter value: explicit language code when
     * explicit, "en" for Auto/English, null when the switch is off.
     */
    fun browseFilter(context: Context): String? = resolved(context).browseFilter

    /**
     * Locale for display dates/numbers. Auto and explicit English keep the
     * shipped US patterns; an explicit language follows that language.
     */
    fun displayLocale(code: String?): Locale {
        val normalized = normalize(code)
        return if (normalized.isEmpty() || normalized == "en") {
            Locale.US
        } else {
            Locale.forLanguageTag(normalized)
        }
    }

    fun displayLocale(context: Context): Locale = displayLocale(selected(context))

    fun currentDisplayLocale(): Locale =
        appContext?.let { displayLocale(it) } ?: Locale.US

    /** Locale-aware clocks keep the device locale under Auto/English (today's behaviour). */
    fun clockLocale(context: Context): Locale {
        val code = selected(context)
        return if (code.isEmpty() || code == "en") Locale.getDefault() else Locale.forLanguageTag(code)
    }

    fun currentClockLocale(): Locale =
        appContext?.let { clockLocale(it) } ?: Locale.getDefault()

    /**
     * Applies the selected UI locale to an Activity base context. Auto and
     * explicit English force English resources so a Spanish device does not
     * receive untranslated-until-picked Spanish UI; every other explicit pick
     * gets its locale's resources with per-string English fallback.
     */
    fun localizedContext(base: Context): Context {
        val code = selected(base)
        val locale = if (code.isEmpty() || code == "en") {
            Locale.ENGLISH
        } else {
            Locale.forLanguageTag(code)
        }
        val configuration = Configuration(base.resources.configuration)
        configuration.setLocale(locale)
        configuration.setLayoutDirection(locale)
        return base.createConfigurationContext(configuration)
    }

    fun languageChangesLocale(before: String?, after: String?): Boolean =
        normalize(before) != normalize(after)

    /** Remembers the selector row to refocus after the locale recreate. */
    fun requestFocusAfterRecreate(key: String) {
        pendingFocusKey = key
    }

    fun consumeFocusAfterRecreate(key: String): Boolean {
        if (pendingFocusKey != key) return false
        pendingFocusKey = null
        return true
    }
}
