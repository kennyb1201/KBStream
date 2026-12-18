package com.kennyb1201.kbstream.ui.components

/**
 * Pure voice-transcript refinement (Batch Q): the first result normally wins,
 * but when it is a poor match against a known title and an alternative is a
 * better prefix/word match, the alternative is chosen. No new recognizer path.
 */
object VoiceSearchRules {
    fun bestTranscript(results: List<String>, catalogTitles: List<String>): String? {
        val cleaned = results.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleaned.isEmpty()) return null
        if (catalogTitles.isEmpty()) return cleaned.first()
        val best = cleaned.maxByOrNull { candidate ->
            val c = candidate.lowercase()
            catalogTitles.maxOfOrNull { title ->
                val t = title.lowercase()
                when {
                    t == c -> 100
                    t.startsWith(c) || c.startsWith(t) -> 80
                    t.contains(c) || c.contains(t) -> 60
                    else -> commonWords(c, t) * 10
                }
            } ?: 0
        }
        return best ?: cleaned.first()
    }

    private fun commonWords(a: String, b: String): Int {
        val wa = a.split(' ').filter { it.length > 2 }.toSet()
        val wb = b.split(' ').filter { it.length > 2 }.toSet()
        return (wa intersect wb).size
    }
}
