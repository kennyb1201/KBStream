package com.kennyb1201.kbstream.data.anime

import android.content.Context
import com.kennyb1201.kbstream.data.kitsu.KitsuAuth
import com.kennyb1201.kbstream.data.kitsu.KitsuTokenStore
import com.kennyb1201.kbstream.data.settings.AppPreferences

/**
 * One resolver for the AniList/Kitsu usernames used by CW, Upcoming, Calendar,
 * Library and Public Lists (spec 2026-12-16, F4).
 *
 * Rule: an explicit saved username wins (including the `""` clear tombstone,
 * which blocks refilling). When no username was ever saved, the connected
 * account's cached viewer name is used. Connect writes the pref only when it
 * has never been set, so an intentionally different public profile survives.
 */
internal object AnimeAccountResolver {

    fun aniListUsername(context: Context): String? {
        val raw = AppPreferences.rawAniListUsername(context)
        if (raw != null) return raw.trim().takeIf { it.isNotEmpty() }
        return runCatching { AniListAuth.viewerName(context) }.getOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    fun kitsuUsername(context: Context): String? {
        val raw = AppPreferences.rawKitsuUsername(context)
        if (raw != null) return raw.trim().takeIf { it.isNotEmpty() }
        return runCatching { KitsuTokenStore(context).read()?.viewerName }.getOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    /** Resolves and backfills a cached/missing connected viewer name, once. */
    suspend fun ensureAniListUsername(context: Context): String? {
        val raw = AppPreferences.rawAniListUsername(context)
        if (raw != null) return raw.trim().takeIf { it.isNotEmpty() }
        val name = try {
            AniListAuth.ensureViewerName(context)
        } catch (error: Exception) {
            null
        }?.trim()?.takeIf { it.isNotEmpty() }
        if (name != null) AppPreferences.setAniListUsername(context, name)
        return name
    }

    suspend fun ensureKitsuUsername(context: Context): String? {
        val raw = AppPreferences.rawKitsuUsername(context)
        if (raw != null) return raw.trim().takeIf { it.isNotEmpty() }
        val name = runCatching { KitsuAuth.viewerName(context) }.getOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        if (name != null) AppPreferences.setKitsuUsername(context, name)
        return name
    }

    /** Connect-time save: only a never-set pref is filled. */
    fun saveAniListOnConnect(context: Context, name: String?) {
        val clean = name?.trim()?.takeIf { it.isNotEmpty() } ?: return
        if (AppPreferences.rawAniListUsername(context) == null) {
            AppPreferences.setAniListUsername(context, clean)
        }
    }

    fun saveKitsuOnConnect(context: Context, name: String?) {
        val clean = name?.trim()?.takeIf { it.isNotEmpty() } ?: return
        if (AppPreferences.rawKitsuUsername(context) == null) {
            AppPreferences.setKitsuUsername(context, clean)
        }
    }
}
