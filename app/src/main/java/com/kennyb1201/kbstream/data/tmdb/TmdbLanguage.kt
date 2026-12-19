package com.kennyb1201.kbstream.data.tmdb

import android.content.Context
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
        return "$language,$ENGLISH_IMAGE_LANGUAGE"
    }

    fun currentLanguageTag(): String {
        val preferred = appContext
            ?.let { AppPreferences.getPreferredAudioLanguage(it) }
            ?.trim()
            .orEmpty()
        if (preferred.isNotEmpty()) return preferred
        return Locale.getDefault().toLanguageTag().ifBlank { "en" }
    }

    /** Null for English so the English URL has no language parameter at all. */
    fun metadataLanguage(): String? = metadataLanguageFor(currentLanguageTag())

    fun imageLanguage(): String = imageLanguageFor(currentLanguageTag())

    /** Cache partition tag: stable, lowercase, filesystem/DB-key safe. */
    fun cacheTag(): String =
        metadataLanguage()?.lowercase(Locale.ROOT)?.replace('-', '_') ?: METADATA_LANGUAGE_KEY
}
