package com.kennyb1201.kbstream.data.addon

import android.content.Context
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.badges.StreamBadge
import com.kennyb1201.kbstream.data.reporting.Redaction
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.domain.streamengine.AudioLanguageClaims
import com.kennyb1201.kbstream.domain.streamengine.StreamRanker
import java.net.URLDecoder
import java.util.Locale

/**
 * SourcePicker Batch B: the one paint rule for add-on-controlled stream rows
 * while a kids profile is active.
 *
 * Adult profiles return the original values untouched. A kids profile never
 * paints a URL, host, token, or adult/profane/spoiler release text from an
 * add-on row. Unsafe fields are masked and the row paints the facts the ranker
 * can prove instead: quality, size and language. Badge-pack image chips are
 * dropped (no remote image request is issued); text-only chips and the derived
 * fact chips may paint.
 *
 * Paint-only: the original [Stream] still travels to playback. This helper
 * returns a copy for the UI and never changes what gets resolved or played.
 */
internal object KidsStreamSanitizer {

    /** True when [profile] is a kids profile (its ceiling is set). */
    fun isKids(profile: ProfileManager.Profile?): Boolean = profile?.kidsMaxAge != null

    /** True when the active profile is a kids profile. */
    fun activeIsKids(): Boolean = isKids(ProfileManager.activeProfile.value)

    /**
     * A field that can never paint on a kids row: a URL/host/token shape
     * (Diagnostics A redaction depth) or adult/profane/spoiler release text.
     */
    private val SCHEME = Regex("""(?i)\b[a-z][a-z0-9+.-]*://""")
    private val MAGNET = Regex("""(?i)\bmagnet:""")
    private val WWW = Regex("""(?i)\bwww\.""")
    private val HOST = Regex("""(?i)\b(?:[a-z0-9-]+\.)+[a-z]{2,24}\b""")
    private val IPV4 = Regex("""\b(?:\d{1,3}\.){3}\d{1,3}\b""")
    private val LOCALHOST = Regex("""(?i)\blocalhost\b""")
    private val QUERY_TOKEN = Regex("""(?i)[?&][a-z0-9_%.-]+=""")
    private val OPAQUE_TOKEN = Regex("""\b[A-Za-z0-9_\-]{24,}\b""")
    private val CREDENTIAL_FIELD = Regex(
        """(?i)\b(?:username|user|usr|login|password|passwd|pwd|pass|pin|token|""" +
            """access_token|refresh_token|id_token|apikey|api_key|api-key|key|secret|""" +
            """client_secret|auth|authorization|session|sid|credential|signature|sig|expires)\b"""
    )
    private val UNSAFE_TEXT = Regex(
        """(?i)\b(?:fuck\w*|shit\w*|bitch\w*|cunt\w*|dick\w*|cock\w*|pussy\w*|""" +
            """whore\w*|slut\w*|asshole\w*|bastard\w*|nigg\w*|faggot\w*|porn\w*|""" +
            """xxx|nude\w*|naked\w*|sex\w*|erotic\w*|hentai|rape\w*|onlyfans|brazzers|""" +
            """playboy|hustler|adult\w*|milf\w*|blowjob\w*|handjob\w*|orgasm\w*|masturbat\w*|""" +
            """penis|vagina|boob\w*|tits|titty|dildo|nsfw\w*|spoiler\w*|horny|sexy|""" +
            """cum\w*|orgy\w*)\b"""
    )

    private fun isUnsafeField(value: String): Boolean {
        val text = value.trim()
        if (text.isEmpty()) return false
        // Existing Diagnostics A redaction is the floor: if it would change
        // the text, the field carries something a kids row must not paint.
        if (Redaction.text(text) != text) return true
        if (SCHEME.containsMatchIn(text) || MAGNET.containsMatchIn(text)) return true
        if (WWW.containsMatchIn(text) || HOST.containsMatchIn(text)) return true
        if (IPV4.containsMatchIn(text) || LOCALHOST.containsMatchIn(text)) return true
        if (QUERY_TOKEN.containsMatchIn(text)) return true
        if (OPAQUE_TOKEN.containsMatchIn(text)) return true
        if (CREDENTIAL_FIELD.containsMatchIn(text)) return true
        if (UNSAFE_TEXT.containsMatchIn(text)) return true
        return false
    }

    /**
     * A text field safe to paint: adult profiles get it verbatim; kids drop
     * the whole field when it carries unsafe text, so no part of a URL/host/
     * token or profane title can leak through.
     */
    fun safeText(value: String?, kids: Boolean): String? {
        if (!kids) return value
        val trimmed = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (isUnsafeField(trimmed)) return null
        return trimmed
    }

    /** Safe word for an add-on tab label; null means the caller must not paint it. */
    fun safeLabel(value: String?, kids: Boolean): String? = safeText(value, kids)

    /** Canonical labels for the language codes [AudioLanguageClaims] returns. */
    private val LANGUAGE_NAMES: Map<String, String> = mapOf(
        "en" to "English", "es" to "Spanish", "fr" to "French", "de" to "German",
        "it" to "Italian", "pt" to "Portuguese", "ru" to "Russian", "ja" to "Japanese",
        "ko" to "Korean", "zh" to "Chinese", "hi" to "Hindi", "ta" to "Tamil",
        "te" to "Telugu", "ml" to "Malayalam", "kn" to "Kannada", "pa" to "Punjabi",
        "bn" to "Bengali", "mr" to "Marathi", "ur" to "Urdu", "fa" to "Persian",
        "ar" to "Arabic", "tr" to "Turkish", "nl" to "Dutch", "cs" to "Czech",
        "sk" to "Slovak", "bg" to "Bulgarian", "sr" to "Serbian", "hr" to "Croatian",
        "he" to "Hebrew", "ro" to "Romanian", "hu" to "Hungarian", "el" to "Greek",
        "sv" to "Swedish", "no" to "Norwegian", "da" to "Danish", "fi" to "Finnish",
        "uk" to "Ukrainian", "pl" to "Polish"
    )

    private fun listingText(stream: Stream): String = listOfNotNull(
        stream.name,
        stream.title,
        stream.description
    ).filter { it.isNotBlank() }.joinToString(" ")

    private fun filenameText(stream: Stream): String {
        val fromLink = stream.url
            ?.substringBefore('?')
            ?.substringAfterLast('/')
            ?.let { path ->
                runCatching { URLDecoder.decode(path, "UTF-8") }.getOrDefault(path)
            }
        return listOfNotNull(stream.behaviorHints?.filename, fromLink)
            .filter { it.isNotBlank() }
            .joinToString(" ")
    }

    private fun languageFacts(stream: Stream): List<String> {
        val claim = AudioLanguageClaims.analyze(listingText(stream), filenameText(stream))
        val names = claim.languages.mapNotNull { code -> LANGUAGE_NAMES[code] }.distinct()
        return buildList {
            if (names.isNotEmpty()) add(names.joinToString(" + "))
            else if (claim.dualMarker) add("Dual audio")
            else if (claim.explicitEnglish) add("English")
        }
    }

    /**
     * The facts a kids row may paint, derived from the ranker's own parse and
     * never from verbatim add-on text. Quality, size and language, in that
     * order; empty when the row proves none of them.
     */
    fun derivedFacts(stream: Stream): List<String> {
        val facts = buildList {
            when (StreamRanker.resolutionRank(stream)) {
                5 -> add("2160p")
                4 -> add("1440p")
                3 -> add("1080p")
                2 -> add("720p")
                1 -> add("480p")
            }
            StreamRanker.sizeGb(stream)?.takeIf { it > 0.0 }?.let { gb ->
                val label = when {
                    gb >= 1024.0 -> String.format(Locale.US, "%.1f TB", gb / 1024.0)
                    gb >= 0.1 -> String.format(Locale.US, "%.1f GB", gb)
                    else -> String.format(Locale.US, "%.0f MB", gb * 1024.0)
                }
                add(label)
            }
            addAll(languageFacts(stream))
        }
        val seen = HashSet<String>()
        return facts.filter { it.isNotBlank() && seen.add(it.lowercase()) }
    }

    /** The derived-facts line a masked kids row paints when it has no safe text. */
    fun derivedFactsLabel(stream: Stream): String =
        derivedFacts(stream).joinToString(" · ")

    /**
     * Badge chips for a row. Adult profiles keep the list verbatim. Kids keep
     * text-only, safe pack chips and add the derived fact chips; every remote
     * image chip is removed so no image request can be issued for the row.
     */
    fun badges(stream: Stream, kids: Boolean): List<StreamBadge> {
        if (!kids) return stream.badges
        val base = stream.badges.filter { badge ->
            badge.imageURL.isBlank() &&
                badge.name.isNotBlank() &&
                safeText(badge.name, true) != null
        }
        val derived = derivedFacts(stream).map { fact ->
            StreamBadge(
                name = fact,
                tagStyle = "filled",
                tagColor = "#26FFFFFF",
                textColor = "#FFE6EAF2",
                borderColor = "#40FFFFFF"
            )
        }
        return (base + derived).distinctBy { it.name.lowercase() }
    }

    /**
     * The paint copy of [stream]. Adult profiles get [stream] itself. Kids get
     * masked name/title/description, text-only/derived badges and no raw URL
     * text; when every text field was masked the row paints its derived facts.
     */
    fun sanitizeForPaint(stream: Stream, kids: Boolean): Stream {
        if (!kids) return stream
        val safeName = safeText(stream.name, true)
        val safeTitle = safeText(stream.title, true)
        val safeDescription = safeText(stream.description, true)
        val facts = derivedFactsLabel(stream)
        return stream.copy(
            name = safeName,
            title = safeTitle ?: if (safeDescription == null) facts.ifBlank { null } else null,
            description = safeDescription,
            addonName = safeText(stream.addonName, true),
            badges = badges(stream, true)
        )
    }

    private fun localizedFallback(context: Context?, resId: Int, english: String): String {
        val ctx = context ?: AppLanguage.configuredContext() ?: return english
        return AppLanguage.localizedContext(ctx).getString(resId)
    }

    /** The release text a picker card paints for [stream], kid-safe when asked. */
    fun displayText(stream: Stream, kids: Boolean, context: Context? = null): String {
        val paint = sanitizeForPaint(stream, kids)
        val joined = listOfNotNull(
            paint.title?.takeIf { it.isNotBlank() },
            paint.description?.takeIf { it.isNotBlank() }
        ).distinct().joinToString(separator = "\n")
        if (joined.isNotBlank()) return joined
        if (kids) {
            return derivedFactsLabel(stream).ifBlank {
                localizedFallback(context, R.string.streams_stream_details_unavailable, "Stream details unavailable")
            }
        }
        return localizedFallback(context, R.string.streams_stream_details_unavailable, "Stream details unavailable")
    }

    /** In-player/one-line row label, kid-safe when asked. */
    fun rowLabel(
        stream: Stream,
        kids: Boolean,
        separator: String = " • ",
        context: Context? = null
    ): String {
        val fallback = localizedFallback(context, R.string.player_current_source, "Current source")
        if (!kids) {
            return listOfNotNull(
                stream.name?.let { Redaction.label(it) },
                stream.title?.let { Redaction.label(it) },
                stream.description?.let { Redaction.label(it) }
            ).filter { it.isNotBlank() }
                .distinct()
                .joinToString(separator)
                .ifBlank { fallback }
        }
        val paint = sanitizeForPaint(stream, true)
        return listOfNotNull(
            paint.name?.takeIf { it.isNotBlank() },
            paint.title?.takeIf { it.isNotBlank() },
            paint.description?.takeIf { it.isNotBlank() }
        ).distinct().joinToString(separator).ifBlank {
            derivedFactsLabel(stream).ifBlank { fallback }
        }
    }
}
