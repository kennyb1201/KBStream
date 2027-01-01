package com.kennyb1201.kbstream.ui.detail

import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.data.tmdb.TmdbReview
import java.util.Locale

/**
 * Reviews language fence (Batch A2/A3).
 *
 * Trakt has no language parameter, so its comments - and any TMDB free text
 * that still looks foreign - are checked on-device with a conservative text
 * detector. Short or ambiguous text is kept; the filter only removes a review
 * when the detector is confident it is in a different language than the app's
 * review language. The profile's own review is never filtered.
 */
internal data class ReviewLanguageFilterResult(
    val kept: List<TmdbReview>,
    val filteredCount: Int
)

internal object ReviewLanguageRules {

    private const val MIN_WORDS = 5
    private const val MIN_LETTERS = 20

    private val WORD = Regex("[\\p{L}]+(?:['’][\\p{L}]+)?")

    private val STOPWORDS: Map<String, Set<String>> = mapOf(
        "en" to setOf(
            "the", "and", "that", "this", "with", "was", "were", "have", "has", "had",
            "not", "but", "for", "you", "are", "from", "they", "what", "when", "where",
            "which", "about", "there", "their", "would", "could", "should", "more",
            "than", "into", "just", "very", "really", "like", "film", "movie", "story",
            "show", "season", "episode", "character", "characters", "acting", "plot",
            "great", "good", "bad", "best", "worst", "time", "people", "because",
            "been", "being", "will", "can", "did", "does", "all", "one", "out", "who",
            "how", "why", "its", "is", "of", "to", "in", "on", "at", "by", "as", "an",
            "i", "we", "he", "she", "his", "her", "him", "them", "us", "my", "your",
            "our", "me", "so", "if", "or", "no", "yes", "watch", "watched", "watching"
        ),
        "es" to setOf(
            "que", "de", "la", "el", "los", "las", "un", "una", "unos", "unas", "por",
            "para", "con", "sin", "como", "pero", "más", "mas", "muy", "este", "esta",
            "estos", "estas", "eso", "esa", "esto", "son", "es", "ser", "estar",
            "tiene", "tienen", "hay", "fue", "fueron", "han", "ha", "del", "al", "se",
            "su", "sus", "lo", "le", "les", "y", "o", "en", "a", "sobre", "entre",
            "cuando", "donde", "porque", "aunque", "también", "tambien", "todo",
            "todos", "toda", "todas", "película", "pelicula", "serie", "temporada",
            "capítulo", "capitulo", "historia", "personajes", "personaje", "actuación",
            "actuacion", "buena", "bueno", "mala", "malo", "mejor", "peor", "ver",
            "visto", "me", "te", "nos", "mi", "mis", "tu", "tus", "él", "ella",
            "ellos", "ellas", "nosotros", "sí", "si", "no", "nada", "mucho", "mucha",
            "muchos", "muchas", "poco", "poca", "hace", "hacer", "puede", "pueden",
            "cómo", "qué"
        ),
        "fr" to setOf(
            "le", "la", "les", "un", "une", "des", "de", "du", "et", "est", "sont",
            "dans", "pour", "par", "sur", "avec", "sans", "que", "qui", "quoi", "pas",
            "ne", "se", "sa", "son", "ses", "ce", "cette", "ces", "au", "aux", "en",
            "il", "elle", "ils", "elles", "je", "tu", "nous", "vous", "on", "mais",
            "ou", "où", "donc", "or", "ni", "car", "très", "tres", "plus", "moins",
            "aussi", "comme", "quand", "alors", "tout", "tous", "toute", "toutes",
            "film", "films", "série", "serie", "saison", "épisode", "episode",
            "histoire", "personnages", "personnage", "acteurs", "acteur", "jeu", "bon",
            "bonne", "mauvais", "mauvaise", "meilleur", "pire", "voir", "vu", "aime",
            "c'est", "cet", "était", "été", "être", "avoir", "fait", "faire", "va",
            "vont", "peut", "peuvent"
        ),
        "de" to setOf(
            "der", "die", "das", "den", "dem", "des", "ein", "eine", "einen", "einem",
            "einer", "und", "ist", "sind", "war", "waren", "nicht", "kein", "keine",
            "mit", "von", "zu", "zum", "zur", "auf", "für", "fur", "über", "uber",
            "unter", "durch", "bei", "nach", "vor", "aus", "als", "wie", "so", "aber",
            "oder", "auch", "noch", "schon", "sehr", "mehr", "wenig", "nur", "ich",
            "du", "er", "sie", "es", "wir", "ihr", "mein", "meine", "dein", "sein",
            "seine", "ihre", "ihren", "dieser", "diese", "dieses", "diesen", "im",
            "am", "um", "da", "dass", "weil", "wenn", "dann", "film", "serie",
            "staffel", "folge", "geschichte", "figuren", "schauspieler",
            "schauspielerinnen", "gut", "gute", "guter", "schlecht", "schlechte",
            "besser", "schlechtester", "sehen", "gesehen", "hat", "haben", "hatte",
            "hatten", "wird", "werden", "kann", "können", "konnen"
        ),
        "pt" to setOf(
            "o", "a", "os", "as", "um", "uma", "uns", "umas", "de", "do", "da", "dos",
            "das", "em", "no", "na", "nos", "nas", "por", "pelo", "pela", "para",
            "com", "sem", "como", "mas", "mais", "muito", "muita", "muitos", "muitas",
            "pouco", "pouca", "que", "quem", "qual", "quando", "onde", "porque", "se",
            "sua", "seu", "suas", "seus", "meu", "minha", "meus", "minhas", "este",
            "esta", "estes", "estas", "isso", "isto", "aquele", "aquela", "são",
            "sao", "é", "foi", "foram", "ser", "estar", "tem", "têm", "havia", "há",
            "ha", "não", "nao", "sim", "também", "tambem", "só", "so", "já", "ja",
            "ainda", "depois", "antes", "entre", "sobre", "filme", "filmes", "série",
            "serie", "temporada", "episódio", "episodio", "história", "historia",
            "personagens", "personagem", "atuação", "atuacao", "ator", "atores",
            "boa", "bom", "ruim", "melhor", "pior", "ver", "visto", "gostei"
        ),
        "it" to setOf(
            "il", "lo", "la", "i", "gli", "le", "un", "uno", "una", "di", "del",
            "dello", "della", "dei", "degli", "delle", "a", "al", "allo", "alla",
            "ai", "agli", "alle", "da", "dal", "dallo", "dalla", "in", "nel",
            "nello", "nella", "nei", "negli", "nelle", "su", "sul", "sullo",
            "sulla", "con", "tra", "fra", "per", "senza", "che", "chi", "cui",
            "quale", "quando", "dove", "perché", "perche", "se", "ma", "o", "e",
            "non", "più", "piu", "molto", "molta", "molti", "molte", "poco", "poca",
            "anche", "come", "questo", "questa", "questi", "queste", "quello",
            "quella", "quelli", "quelle", "suo", "sua", "suoi", "sue", "mio", "mia",
            "miei", "mie", "sono", "è", "era", "erano", "essere", "avere", "ha",
            "hanno", "ho", "hai", "film", "serie", "stagione", "episodio", "storia",
            "personaggi", "personaggio", "recitazione", "attore", "attori", "buono",
            "buona", "bello", "bella", "brutto", "brutta", "migliore", "peggiore",
            "vedere", "visto", "mi", "ti", "ci", "vi", "si", "ne"
        )
    )

    /** Base language code the app's review fence targets (Auto/English -> en). */
    fun targetLanguage(explicitAppLanguage: String?): String {
        val normalized = AppLanguage.normalize(explicitAppLanguage)
        if (normalized.isEmpty()) return "en"
        return languageCode(normalized)
    }

    fun languageCode(tag: String?): String {
        val clean = tag?.trim().orEmpty()
        if (clean.isEmpty()) return "en"
        val code = Locale.forLanguageTag(clean).language.lowercase(Locale.ROOT)
        return if (code.isBlank() || code == "und") "en" else code
    }

    /**
     * The language a review is confidently in, or null when it is short,
     * ambiguous or not confidently Latin-script-readable. Source-marked
     * English fallback rows count as English.
     */
    fun detectLanguage(raw: String): String? {
        val cleaned = cleanReviewText(raw)
        if (cleaned.isBlank()) return null
        val text = cleaned.replace('’', '\'').lowercase(Locale.ROOT)

        var kana = 0
        var hangul = 0
        var cyrillic = 0
        var han = 0
        var arabic = 0
        var hebrew = 0
        var thai = 0
        var devanagari = 0
        var greek = 0
        for (ch in text) {
            when (ch.code) {
                in 0x3040..0x30FF -> kana++
                in 0xAC00..0xD7AF, in 0x1100..0x11FF -> hangul++
                in 0x0400..0x04FF -> cyrillic++
                in 0x4E00..0x9FFF -> han++
                in 0x0600..0x06FF -> arabic++
                in 0x0590..0x05FF -> hebrew++
                in 0x0E00..0x0E7F -> thai++
                in 0x0900..0x097F -> devanagari++
                in 0x0370..0x03FF -> greek++
            }
        }
        if (kana > 0 && kana + han >= 6) return "ja"
        if (hangul >= 4) return "ko"
        if (cyrillic >= 8) return "ru"
        if (han >= 8) return "zh"
        if (arabic >= 8) return "ar"
        if (hebrew >= 8) return "he"
        if (thai >= 8) return "th"
        if (devanagari >= 8) return "hi"
        if (greek >= 8) return "el"

        val tokens = WORD.findAll(text).map { it.value }.toList()
        if (tokens.size < MIN_WORDS) return null
        val letters = tokens.sumOf { token -> token.count { it.isLetter() } }
        if (letters < MIN_LETTERS) return null

        val scores = mutableMapOf<String, Int>()
        STOPWORDS.forEach { (lang, words) ->
            val hits = tokens.count { words.contains(it) }
            if (hits > 0) scores[lang] = hits
        }
        if (text.any { it == 'ñ' || it == '¿' || it == '¡' }) {
            scores["es"] = (scores["es"] ?: 0) + 2
        }
        if (text.any { it == 'ã' || it == 'õ' }) {
            scores["pt"] = (scores["pt"] ?: 0) + 2
        }
        if (text.any { it == 'ß' }) {
            scores["de"] = (scores["de"] ?: 0) + 2
        }
        if (text.any { it == 'œ' }) {
            scores["fr"] = (scores["fr"] ?: 0) + 2
        }

        val ranked = scores.entries.sortedByDescending { it.value }
        val top = ranked.firstOrNull() ?: return null
        val second = ranked.getOrNull(1)?.value ?: 0
        val minimum = maxOf(2, (tokens.size + 5) / 6)
        if (top.value < minimum) return null
        if (second > 0 && top.value - second < maxOf(1, top.value / 4)) return null
        return top.key
    }

    fun effectiveLanguage(review: TmdbReview): String? {
        review.detectedLanguage
            ?.takeIf { it.isNotBlank() && !it.equals("und", ignoreCase = true) }
            ?.let { return languageCode(it) }
        if (review.language.equals("en", ignoreCase = true)) return "en"
        return detectLanguage(review.content)
    }

    /** Friendly display name for a detected language code. */
    fun displayName(code: String): String {
        val language = languageCode(code)
        val name = Locale.forLanguageTag(language).getDisplayLanguage(Locale.getDefault())
        return name.takeIf { it.isNotBlank() && !it.equals(language, ignoreCase = true) }
            ?: language.uppercase(Locale.ROOT)
    }

    /**
     * Filter both legs to the app language when the English-only toggle is on.
     *
     * - The profile's own review is never dropped.
     * - Short/ambiguous rows (detector null) stay.
     * - G2 labelled English fallback rows stay for a non-English profile so
     *   the app-language-first/English-fallback behavior is unchanged.
     */
    fun filterReviews(
        reviews: List<TmdbReview>,
        targetLanguage: String,
        englishOnly: Boolean
    ): ReviewLanguageFilterResult {
        if (!englishOnly) return ReviewLanguageFilterResult(reviews, 0)
        val target = languageCode(targetLanguage)
        val kept = ArrayList<TmdbReview>(reviews.size)
        var filtered = 0
        for (review in reviews) {
            if (review.own) {
                kept += review
                continue
            }
            val detected = effectiveLanguage(review)
            if (detected == null || detected == target) {
                kept += review
                continue
            }
            if (target != "en" && review.language.equals("en", ignoreCase = true)) {
                // G2 labelled English fallback for a non-English profile.
                kept += review
                continue
            }
            filtered++
        }
        return ReviewLanguageFilterResult(kept, filtered)
    }

    /** Language label for a foreign review when the toggle is off. */
    fun foreignLanguageLabel(review: TmdbReview, targetLanguage: String): String? {
        val detected = effectiveLanguage(review) ?: return null
        if (detected == languageCode(targetLanguage)) return null
        return displayName(detected)
    }
}
