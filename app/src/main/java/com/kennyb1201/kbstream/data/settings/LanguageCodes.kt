package com.kennyb1201.kbstream.data.settings

/**
 * One source of truth for every language the app can offer.
 *
 * Each provider spells a language differently: Android resource qualifiers
 * (values-pt-rBR), TMDB metadata/original-language tags (pt-BR), TVDB/Fanart
 * three-letter codes, and muxer track tags both 639-2 B and T forms. Every leg
 * reads this table instead of keeping its own mapping.
 */
object LanguageCodes {

    data class Spec(
        val appCode: String,
        val englishName: String,
        val ownName: String,
        val resourceQualifier: String,
        val tmdbMetadata: String,
        val tmdbOriginal: String,
        val tvdb: String,
        val fanart: String,
        val trackTags: Set<String>,
        val rankerNames: Set<String>
    )

    private fun spec(
        code: String,
        english: String,
        own: String,
        resource: String = code,
        tmdb: String = code,
        original: String = code,
        tvdb: String,
        fanart: String = tvdb,
        tracks: Set<String>,
        names: Set<String> = emptySet()
    ) = Spec(code, english, own, resource, tmdb, original, tvdb, fanart, tracks, names + english.lowercase())

    val ALL: List<Spec> = listOf(
        spec("en", "English", "English", tvdb = "eng", tracks = setOf("en", "eng")),
        spec("es", "Spanish", "Español", tvdb = "spa", tracks = setOf("es", "spa")),
        spec("de", "German", "Deutsch", tvdb = "ger", tracks = setOf("de", "ger", "deu")),
        spec("ja", "Japanese", "日本語", tvdb = "jpn", tracks = setOf("ja", "jpn")),
        spec("fr", "French", "Français", tvdb = "fre", tracks = setOf("fr", "fre", "fra")),
        spec("ko", "Korean", "한국어", tvdb = "kor", tracks = setOf("ko", "kor")),
        spec("zh-Hans", "Chinese (Simplified)", "简体中文", resource = "b+zh+Hans", tmdb = "zh-CN", original = "zh", tvdb = "chi", tracks = setOf("zh", "zho", "chi", "cmn", "yue")),
        spec("zh-Hant", "Chinese (Traditional)", "繁體中文", resource = "b+zh+Hant", tmdb = "zh-TW", original = "zh", tvdb = "chi", tracks = setOf("zh", "zho", "chi", "cmn", "yue")),
        spec("pt", "Portuguese", "Português", resource = "pt-rBR", tmdb = "pt-BR", original = "pt", tvdb = "por", tracks = setOf("pt", "por")),
        spec("it", "Italian", "Italiano", tvdb = "ita", tracks = setOf("it", "ita")),
        spec("ru", "Russian", "Русский", tvdb = "rus", tracks = setOf("ru", "rus")),
        spec("ar", "Arabic", "العربية", tvdb = "ara", tracks = setOf("ar", "ara")),
        spec("hi", "Hindi", "हिन्दी", tvdb = "hin", tracks = setOf("hi", "hin"), names = setOf("hindi")),
        spec("bn", "Bengali", "বাংলা", tvdb = "ben", tracks = setOf("bn", "ben"), names = setOf("bengali")),
        spec("ta", "Tamil", "தமிழ்", tvdb = "tam", tracks = setOf("ta", "tam"), names = setOf("tamil")),
        spec("te", "Telugu", "తెలుగు", tvdb = "tel", tracks = setOf("te", "tel"), names = setOf("telugu")),
        spec("mr", "Marathi", "मराठी", tvdb = "mar", tracks = setOf("mr", "mar"), names = setOf("marathi")),
        spec("pa", "Punjabi", "ਪੰਜਾਬੀ", tvdb = "pan", tracks = setOf("pa", "pan"), names = setOf("punjabi")),
        spec("ml", "Malayalam", "മലയാളം", tvdb = "mal", tracks = setOf("ml", "mal"), names = setOf("malayalam")),
        spec("kn", "Kannada", "ಕನ್ನಡ", tvdb = "kan", tracks = setOf("kn", "kan"), names = setOf("kannada")),
        spec("tr", "Turkish", "Türkçe", tvdb = "tur", tracks = setOf("tr", "tur")),
        spec("nl", "Dutch", "Nederlands", tvdb = "nld", tracks = setOf("nl", "dut", "nld")),
        spec("pl", "Polish", "Polski", tvdb = "pol", tracks = setOf("pl", "pol")),
        spec("uk", "Ukrainian", "Українська", tvdb = "ukr", tracks = setOf("uk", "ukr")),
        spec("cs", "Czech", "Čeština", tvdb = "cze", tracks = setOf("cs", "cze", "ces")),
        spec("el", "Greek", "Ελληνικά", tvdb = "ell", tracks = setOf("el", "gre", "ell")),
        spec("ro", "Romanian", "Română", tvdb = "rum", tracks = setOf("ro", "rum", "ron")),
        spec("hu", "Hungarian", "Magyar", tvdb = "hun", tracks = setOf("hu", "hun")),
        spec("sv", "Swedish", "Svenska", tvdb = "swe", tracks = setOf("sv", "swe")),
        spec("da", "Danish", "Dansk", tvdb = "dan", tracks = setOf("da", "dan")),
        spec("no", "Norwegian", "Norsk bokmål", resource = "nb", tvdb = "nor", tracks = setOf("no", "nb", "nor", "nob")),
        spec("fi", "Finnish", "Suomi", tvdb = "fin", tracks = setOf("fi", "fin")),
        spec("id", "Indonesian", "Bahasa Indonesia", tvdb = "ind", tracks = setOf("id", "ind")),
        spec("ms", "Malay", "Bahasa Melayu", tvdb = "may", tracks = setOf("ms", "may", "msa")),
        spec("th", "Thai", "ไทย", tvdb = "tha", tracks = setOf("th", "tha")),
        spec("vi", "Vietnamese", "Tiếng Việt", tvdb = "vie", tracks = setOf("vi", "vie")),
        spec("fil", "Filipino", "Filipino", resource = "fil", tmdb = "tl", original = "tl", tvdb = "tgl", tracks = setOf("fil", "tgl", "tl"), names = setOf("filipino", "tagalog")),
        spec("he", "Hebrew", "עברית", tvdb = "heb", tracks = setOf("he", "heb")),
        spec("ur", "Urdu", "اردو", tvdb = "urd", tracks = setOf("ur", "urd"), names = setOf("urdu")),
        spec("fa", "Persian", "فارسی", tvdb = "per", tracks = setOf("fa", "per", "fas"), names = setOf("persian", "farsi"))
    )

    private val BY_CODE: Map<String, Spec> = ALL.associateBy { it.appCode }

    fun byCode(code: String?): Spec? {
        val clean = code?.trim().orEmpty()
        if (clean.isEmpty()) return null
        BY_CODE[clean]?.let { return it }
        if (clean.equals("zh", ignoreCase = true)) return BY_CODE["zh-Hans"]
        val language = clean.substringBefore('-').substringBefore('_').lowercase()
        if (language == "zh") return BY_CODE["zh-Hans"]
        return BY_CODE[language]
    }

    /** Canonical app code: stored legacy "zh" migrates to "zh-Hans". */
    fun canonicalCode(code: String?): String? {
        val clean = code?.trim().orEmpty()
        if (clean.isEmpty()) return null
        if (clean.equals("zh", ignoreCase = true)) return "zh-Hans"
        return byCode(clean)?.appCode
    }

    val trackGroups: Map<String, Set<String>> =
        ALL.groupBy { if (it.appCode.startsWith("zh-")) "zh" else it.appCode }
            .mapValues { (_, specs) -> specs.flatMap { it.trackTags }.toSet() }
}
