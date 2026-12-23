package com.kennyb1201.kbstream.ui.search

import android.content.Context
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

/**
 * Per-profile record of the browse chips the user hid from the long-press
 * menu on a submenu chip.
 *
 * Stored as a SharedPreferences string set under the profile-scoped name
 * (see [ProfileStorage.prefsName]) exactly like the watched overrides, so
 * hiding a chip on one profile never removes it from another profile's
 * sidebar.
 *
 * A key is "<categoryKey>\u0001<chip name>". The NAME is the identity
 * rather than the TMDB id on purpose: keyword and collection chips are
 * resolved at runtime, so their ids are not known until the resolver has
 * run, and a name survives a resolve, a disk-cache refresh, and the
 * kids/adult list swap unchanged. Names are unique within a category.
 */
object BrowseChipVisibility {

    private const val PREFS = "kbstream_hidden_browse_chips"
    private const val KEY_HIDDEN = "hidden"
    private const val SEPARATOR = "\u0001"

    /** Stable identity for one chip. */
    fun key(categoryKey: String, name: String): String =
        "$categoryKey$SEPARATOR${name.trim()}"

    fun hiddenKeys(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_HIDDEN, emptySet()).orEmpty()

    /**
     * Moves legacy display-name keys onto the entry's canonical name.
     *
     * A chip hidden in one UI language keeps that language's display string in
     * an older prefs record. Matching it against the entries we know (the
     * canonical English list and the current localized list) maps it back to
     * the stable canonical key. Unknown keys in a category whose entries are
     * known are dropped as orphans; runtime keyword/collection categories that
     * have not resolved yet are kept until their entries arrive.
     */
    // Legacy genre records were keyed by the localized TMDB genre name. The
    // canonical list is English, so a record made in es/de/ja must still map
    // back when the UI switches language before its first migration read.
    private val GENRE_ALIASES: Map<Int, List<String>> = mapOf(
        28 to listOf("Acción", "Action", "アクション"),
        12 to listOf("Aventura", "Abenteuer", "アドベンチャー"),
        16 to listOf("Animación", "Animation", "アニメーション"),
        35 to listOf("Comedia", "Komödie", "コメディ"),
        80 to listOf("Crimen", "Krimi", "犯罪"),
        99 to listOf("Documental", "Dokumentarfilm", "ドキュメンタリー"),
        18 to listOf("Drama", "ドラマ"),
        10751 to listOf("Familia", "Familie", "ファミリー"),
        14 to listOf("Fantasía", "Fantasy", "ファンタジー"),
        36 to listOf("Historia", "Historie", "歴史"),
        27 to listOf("Terror", "Horror", "ホラー"),
        10402 to listOf("Música", "Musik", "音楽"),
        9648 to listOf("Misterio", "Mystery", "ミステリー"),
        10749 to listOf("Romance", "Liebesfilm", "ロマンス"),
        878 to listOf("Ciencia ficción", "Science Fiction", "SF"),
        10770 to listOf("Película de TV", "Fernsehfilm", "テレビ映画"),
        53 to listOf("Suspense", "Thriller", "スリラー"),
        10752 to listOf("Bélica", "Kriegsfilm", "戦争"),
        37 to listOf("Western", "西部劇")
    )

    fun migrate(keys: Set<String>, categories: List<BrowseCategory>): Set<String> {
        if (keys.isEmpty()) return emptySet()
        val byCategory = categories.associateBy { it.key }
        val aliases = HashMap<String, String>()
        categories.forEach { category ->
            val prefix = "${category.key}$SEPARATOR"
            category.entries.forEach { entry ->
                val canonical = entry.canonicalName.ifBlank { entry.name }.trim()
                aliases[prefix + canonical] = prefix + canonical
                if (entry.name.isNotBlank()) aliases[prefix + entry.name.trim()] = prefix + canonical
                if (category.key == "genres") {
                    GENRE_ALIASES[entry.id].orEmpty().forEach { alias ->
                        aliases.putIfAbsent(prefix + alias, prefix + canonical)
                    }
                }
            }
        }
        val out = LinkedHashSet<String>()
        keys.forEach { stored ->
            val cut = stored.indexOf(SEPARATOR)
            if (cut <= 0) return@forEach
            val categoryKey = stored.substring(0, cut)
            val category = byCategory[categoryKey] ?: return@forEach
            val mapped = aliases[stored]
            when {
                mapped != null -> out += mapped
                category.entries.isEmpty() -> out += stored
                else -> Unit // drop an unmappable orphan after migration
            }
        }
        return out
    }

    /** Writes a migrated set only when it changed; returns the live set. */
    fun replaceHiddenKeys(context: Context, keys: Set<String>): Set<String> {
        val current = hiddenKeys(context)
        if (current == keys) return current
        prefs(context).edit().putStringSet(KEY_HIDDEN, keys).apply()
        return keys
    }

    /** Hides one chip; returns the updated set. */
    fun hide(context: Context, categoryKey: String, name: String): Set<String> {
        val updated = hiddenKeys(context).toMutableSet().apply {
            add(key(categoryKey, name))
        }
        prefs(context).edit().putStringSet(KEY_HIDDEN, updated).apply()
        return updated
    }

    /**
     * Brings back every chip hidden in one category; returns the updated
     * set. Scoped to the category so "unhide" on the Studios strip can
     * never resurrect a chip the user hid under Services & Networks.
     */
    fun unhideAll(context: Context, categoryKey: String): Set<String> {
        val prefix = "$categoryKey$SEPARATOR"
        val updated = hiddenKeys(context).filterNot { it.startsWith(prefix) }.toSet()
        prefs(context).edit().putStringSet(KEY_HIDDEN, updated).apply()
        return updated
    }

    /**
     * The chip that takes a hidden chip's place, as its [key]: the chip after
     * it in [names], or the one before it when the hidden chip was the last.
     * Null when the hidden chip is not in the list, or is the only one in it.
     *
     * Pure, and separate from [hide], because the screen has to NAME that chip
     * and hand the focus over BEFORE the hidden one leaves the composition.
     * The hidden chip's own node cannot be asked (it is the one going), and
     * once the focus owner empties the framework fills it with the category
     * strip - the list scrolls up - which the ViewModel's own armed neighbor
     * then answers a frame late, pulling it back down. Two jumps instead of
     * none. Clamped rather than wrapped, the same rule the armed neighbor
     * uses: hiding the last chip must land on the chip that is now last.
     */
    fun successorKey(categoryKey: String, names: List<String>, name: String): String? {
        val index = names.indexOfFirst { it.trim() == name.trim() }
        val successor = successorIndexAfter(names.size, index) ?: return null
        return key(categoryKey, names[successor])
    }

    /** How many chips of [categoryKey] are currently hidden. */
    fun countHidden(categoryKey: String, hidden: Set<String>): Int {
        val prefix = "$categoryKey$SEPARATOR"
        return hidden.count { it.startsWith(prefix) }
    }

    private fun prefs(context: Context) = Prefs.file(context, ProfileStorage.prefsName(context, PREFS))
}
