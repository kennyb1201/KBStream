package com.kennyb1201.kbstream.data.iptv

import android.content.Context
import android.content.SharedPreferences
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileStorage

/**
 * Batch B3: the orphan sweep's key rules.
 *
 * Cached playlist rows, guide matches, guide rows and the prefs entries that
 * embed a source URL are all keyed by that URL. When the URL is edited or a
 * source is removed, the old URL's keys are the orphans; these helpers answer
 * which keys belong to a URL and which URLs are still referenced so the sweep
 * never touches a live source.
 */
internal object GuideOrphanCleanup {

    /** Prefs prefixes whose key suffix is a guide URL. */
    val GUIDE_URL_KEY_PREFIXES = listOf(
        "guide_etag_",
        "guide_last_modified_",
        "epg_import_checkpoint_",
        "epg_import_last_run_",
        "guide_import_stamp_"
    )

    /** The guide URL embedded in [key], or null when [key] carries none. */
    fun guideUrlInKey(key: String): String? {
        for (prefix in GUIDE_URL_KEY_PREFIXES) {
            if (key.startsWith(prefix)) {
                return key.removePrefix(prefix).takeIf { it.isNotBlank() }
            }
        }
        return null
    }

    /** Removes guide-prefs keys whose URL is not in [referencedGuideUrls]. */
    fun clearOrphanPrefs(
        prefs: SharedPreferences,
        referencedGuideUrls: Collection<String>
    ): Int {
        val editor = prefs.edit()
        var removed = 0
        prefs.all.keys.toList().forEach { key ->
            val url = guideUrlInKey(key) ?: return@forEach
            if (!isReferenced(url, referencedGuideUrls)) {
                editor.remove(key)
                removed++
            }
        }
        if (removed > 0) editor.apply()
        return removed
    }

    /** Removes per-source stamps for sources no longer referenced. */
    fun clearOrphanStamps(
        prefs: SharedPreferences,
        referencedGuideUrls: Collection<String>
    ): Int {
        val stamps = GuideSourceStamps.read(prefs)
        val kept = stamps.filterKeys { isReferenced(it, referencedGuideUrls) }
        if (kept.size == stamps.size) return 0
        GuideSourceStamps.write(prefs, kept)
        return stamps.size - kept.size
    }

    fun isReferenced(url: String, referenced: Collection<String>): Boolean {
        val wanted = url.trim()
        if (wanted.isEmpty()) return false
        return referenced.any { it.trim().equals(wanted, ignoreCase = true) }
    }

    /** The active profile's `iptv_prefs` store, as the sweep writes it. */
    fun activePrefs(context: Context): SharedPreferences =
        Prefs.file(
            context.applicationContext,
            ProfileStorage.prefsName(context.applicationContext, GuideFiles.PREFS)
        )
}
