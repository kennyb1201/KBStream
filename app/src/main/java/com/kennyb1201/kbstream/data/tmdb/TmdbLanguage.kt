package com.kennyb1201.kbstream.data.tmdb

import android.content.Context
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.data.settings.AppPreferences
import java.util.Locale

/**
 * Batch O1: the single place TMDB metadata and artwork language is resolved.
 *
 * English stays byte-identical: metadata gets no `language` query parameter
 * (null is omitted by Retrofit) and artwork keeps `en,null`. Every other
 * locale asks for metadata in that language and artwork as `<lang>,en,null`
 * so null-language (textless) art remains the last resort behind English.
 *
 * The profile's preferred audio language is the per-profile preference (the
 * same one TVDB artwork already honours); when it is unset the device locale
 * is used. A kids profile carries its own store, so its language wins over the
 * device where they differ.
 */
object TmdbLanguage {
    const val ENGLISH_IMAGE_LANGUAGE = "en,null"
    const val ENGLISH_REVIEW_LANGUAGE = "en-US"
    private const val METADATA_LANGUAGE_KEY = "en"

    @Volatile
    private var appContext: Context? = null

    fun configure(context: Context) {
        appContext = context.applicationContext
    }

    /** Pure metadata-language rule: null means "omit the parameter" (English). */
    fun metadataLanguageFor(tag: String?): String? {
        val clean = tag?.trim().orEmpty()
        if (clean.isEmpty()) return null
        val locale = Locale.forLanguageTag(clean)
        val language = locale.language.lowercase(Locale.ROOT)
        if (language.isEmpty() || language == METADATA_LANGUAGE_KEY) return null
        val spec = com.kennyb1201.kbstream.data.settings.LanguageCodes.byCode(clean)
        if (spec != null && clean.equals(spec.appCode, ignoreCase = true)) {
            return spec.tmdbMetadata
        }
        return clean
    }

    /** Pure artwork-language rule: English keeps the exact legacy value. */
    fun imageLanguageFor(tag: String?): String {
        val clean = tag?.trim().orEmpty()
        if (clean.isEmpty()) return ENGLISH_IMAGE_LANGUAGE
        val locale = Locale.forLanguageTag(clean)
        val language = locale.language.lowercase(Locale.ROOT)
        if (language.isEmpty() || language == METADATA_LANGUAGE_KEY) {
            return ENGLISH_IMAGE_LANGUAGE
        }
        val spec = com.kennyb1201.kbstream.data.settings.LanguageCodes.byCode(clean)
        val art = if (spec != null && clean.equals(spec.appCode, ignoreCase = true)) {
            spec.tmdbOriginal
        } else {
            language
        }
        return "$art,$ENGLISH_IMAGE_LANGUAGE"
    }

    /**
     * Resolution order: explicit App language first; under Auto only, the
     * legacy preferred-audio preference, then the device locale. Explicit
     * English therefore ignores a non-English audio preference, while Auto
     * stays byte-identical to the pre-selector app.
     */
    fun resolveLanguageTag(
        explicitAppLanguage: String?,
        audioPreference: String?,
        deviceTag: String?
    ): String {
        val explicit = explicitAppLanguage?.trim().orEmpty()
        if (explicit.isNotEmpty()) return explicit
        val preferred = audioPreference?.trim().orEmpty()
        if (preferred.isNotEmpty()) return preferred
        return deviceTag?.trim().orEmpty().ifBlank { "en" }
    }

    /**
     * Language query for rails/feeds whose old behaviour omitted TMDB's
     * `language` query parameter. Auto keeps returning null so Retrofit omits
     * the parameter and the response stays byte-identical to the pre-selector
     * app; explicit English sends "en"; other explicit languages send their
     * code.
     */
    fun railLanguageTag(): String? =
        appContext
            ?.let { AppLanguage.selected(it) }
            ?.takeIf { it.isNotEmpty() }

    /** The explicit app language only; Auto returns null (legacy English scope). */
    fun explicitAppLanguage(): String? =
        appContext
            ?.let { AppLanguage.selected(it) }
            ?.takeIf { it.isNotEmpty() }

    fun currentLanguageTag(): String = resolveLanguageTag(
        explicitAppLanguage = appContext?.let { AppPreferences.getAppLanguage(it) },
        audioPreference = appContext?.let { AppPreferences.getPreferredAudioLanguage(it) },
        deviceTag = Locale.getDefault().toLanguageTag()
    )

    /** Null for English so the English URL has no language parameter at all. */
    fun metadataLanguage(): String? = metadataLanguageFor(currentLanguageTag())

    fun imageLanguage(): String = imageLanguageFor(currentLanguageTag())

    /**
     * Reviews language fence (Batch A1): every TMDB review request sends an
     * explicit language. Auto and English are English-enforced (`en-US`); an
     * explicit non-English app language asks for that language, like G2.
     */
    fun reviewLanguageFor(explicitAppLanguage: String?): String {
        val normalized = AppLanguage.normalize(explicitAppLanguage)
        if (normalized.isEmpty() || normalized == METADATA_LANGUAGE_KEY) {
            return ENGLISH_REVIEW_LANGUAGE
        }
        return metadataLanguageFor(normalized) ?: ENGLISH_REVIEW_LANGUAGE
    }

    /** The explicit language parameter every TMDB review page sends. */
    fun reviewLanguage(): String =
        reviewLanguageFor(appContext?.let { AppLanguage.selected(it) })

    /** Base language code of the reviews request (en-US -> en). */
    fun reviewLanguageCode(): String =
        Locale.forLanguageTag(reviewLanguage()).language.lowercase(Locale.ROOT)
            .ifBlank { METADATA_LANGUAGE_KEY }

    /** Cache partition tag for the language actually sent to reviews. */
    fun reviewLanguageCacheTag(): String =
        reviewLanguage().lowercase(Locale.ROOT).replace('-', '_')

    /** Cache partition tag: stable, lowercase, filesystem/DB-key safe. */
    fun cacheTag(): String =
        metadataLanguage()?.lowercase(Locale.ROOT)?.replace('-', '_') ?: METADATA_LANGUAGE_KEY

    /**
     * Cache partition for logo-bearing artwork. Auto and explicit English share
     * metadata language `en` but have different neutral-logo rules, so their
     * artwork rows must never collide.
     */
    fun logoCacheTag(): String = logoCacheTagFor(explicitAppLanguage(), cacheTag())

    /** Pure logo-cache partition: explicit English is stricter than Auto's `en`. */
    internal fun logoCacheTagFor(explicitAppLanguage: String?, baseTag: String): String {
        val explicit = explicitAppLanguage
            ?.let(AppLanguage::normalize)
            ?.takeIf { it.isNotEmpty() }
        val strictEnglish = explicit != null &&
            Locale.forLanguageTag(explicit).language.equals(METADATA_LANGUAGE_KEY, ignoreCase = true)
        return if (strictEnglish) "$METADATA_LANGUAGE_KEY" + "_strict" else baseTag
    }
}
