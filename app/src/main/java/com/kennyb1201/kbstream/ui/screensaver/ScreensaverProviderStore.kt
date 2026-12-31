package com.kennyb1201.kbstream.ui.screensaver

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import com.kennyb1201.kbstream.data.addon.MetaPreview
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.tmdb.TmdbWatchProviderEntry
import com.kennyb1201.kbstream.data.tmdb.tmdbImage
import com.kennyb1201.kbstream.ui.home.screensaverProviderPrimary
import kotlinx.coroutines.CancellationException

/**
 * The primary watch provider the screensaver draws beside its eyebrow.
 *
 * Logo only: [provider] carries the name for accessibility, but the overlay
 * never paints it. A provider without a logoPath is not stored, so the overlay
 * hides the provider instead of drawing an initial-letter tile.
 */
internal data class ScreensaverProviderBadge(
    val provider: TmdbWatchProviderEntry,
    val region: String
)

/**
 * Process-wide memo for the screensaver's provider badge, per profile.
 *
 * The idle warm pass fills it for Home/Settings/Search while a slide starts the
 * same lookup for every other surface. Both paths gate on the per-profile
 * Watch Providers toggle before touching the repository, so OFF costs zero
 * provider requests. The snapshot map lets a logo that lands mid-slide redraw
 * the corner without waiting for the next cycle or delaying the slide.
 */
internal object ScreensaverProviderStore {

    private val badges = mutableStateMapOf<String, ScreensaverProviderBadge>()
    private val lock = Any()
    private val attempted = mutableSetOf<String>()
    private val inFlight = mutableSetOf<String>()

    private fun key(context: Context, item: MetaPreview): String {
        val profile = ProfileStorage.activeProfileId(context) ?: "default"
        return "$profile|${item.id}:${item.type}"
    }

    /** Snapshot read for composition: a plain lookup, never a network call. */
    fun badge(context: Context, item: MetaPreview): ScreensaverProviderBadge? =
        badges[key(context, item)]

    /**
     * Resolves and remembers the primary provider logo for [item].
     *
     * [tmdbId] is supplied by the Home warm pass, which already resolved the
     * detail; other surfaces pass null and let this resolve an IMDb id once.
     * Failures are hidden and never thrown to the caller.
     */
    suspend fun warm(
        context: Context,
        item: MetaPreview,
        tmdbId: Int? = null,
        repository: TmdbRepository? = null
    ) {
        if (!AppPreferences.getWatchProvidersEnabled(context)) return
        val key = key(context, item)
        synchronized(lock) {
            if (key in badges || key in attempted || key in inFlight) return
            inFlight += key
        }
        var completed = false
        try {
            val repo = repository ?: TmdbRepository.getInstance(context)
            val id = tmdbId?.takeIf { it > 0 } ?: tmdbIdFor(repo, item)
            if (id == null || id <= 0) {
                completed = true
                return
            }
            val providers = repo.watchProviders(item.type, id)
            val primary = screensaverProviderPrimary(
                providers = providers,
                kids = repo.kidsMaxAge() != null
            )
            val logoUrl = tmdbImage(primary?.logoPath, "w92")
            if (providers != null && primary != null && logoUrl != null) {
                badges[key] = ScreensaverProviderBadge(
                    provider = primary,
                    region = providers.region
                )
            }
            completed = true
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            completed = true
        } finally {
            synchronized(lock) {
                inFlight -= key
                if (completed) attempted += key
            }
        }
    }

    private suspend fun tmdbIdFor(repository: TmdbRepository, item: MetaPreview): Int? {
        val raw = item.id.trim()
        return when {
            raw.startsWith("tmdb:", ignoreCase = true) ->
                raw.substringAfter(":").toIntOrNull()

            raw.toIntOrNull() != null -> raw.toIntOrNull()

            raw.startsWith("tt", ignoreCase = true) ->
                repository.fetchEnrichedMetaCached(raw, item.type)?.id

            else -> null
        }
    }

    /** Clears the memo (tests). */
    fun resetForTests() {
        badges.clear()
        synchronized(lock) {
            attempted.clear()
            inFlight.clear()
        }
    }
}
