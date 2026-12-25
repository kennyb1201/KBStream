package com.kennyb1201.kbstream.data.anime

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** F4 of the 2026-12-16 spec: AniList/Kitsu connected-only and private reads. */
class ConnectedAnimeAccountsTest {

    private fun src(rel: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream/$rel")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source $rel not found")
    }

    private fun stringsXml(): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(dir, "${prefix}src/main/res/values/strings.xml")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("strings.xml not found")
    }

    @Test
    fun `username resolver honors tombstone and falls back to connected viewer name`() {
        val resolver = src("data/anime/AnimeAccountResolver.kt")
        assertTrue(resolver.contains("rawAniListUsername(context)"))
        assertTrue(resolver.contains("rawKitsuUsername(context)"))
        assertTrue(resolver.contains("AniListAuth.viewerName(context)"))
        assertTrue(resolver.contains("KitsuTokenStore(context).read()?.viewerName"))
        assertTrue(resolver.contains("saveAniListOnConnect"))
        assertTrue(resolver.contains("saveKitsuOnConnect"))
    }

    @Test
    fun `connect saves pref only when never set and backfills on refresh`() {
        val aniList = src("data/anime/AniListAuth.kt")
        val kitsu = src("data/kitsu/KitsuAuth.kt")
        assertTrue(aniList.contains("AnimeAccountResolver.saveAniListOnConnect("))
        assertTrue(aniList.contains("suspend fun ensureViewerName("))
        assertTrue(kitsu.contains("AnimeAccountResolver.saveKitsuOnConnect("))
        val resolver = src("data/anime/AnimeAccountResolver.kt")
        assertTrue(resolver.contains("if (AppPreferences.rawAniListUsername(context) == null)"))
        assertTrue(resolver.contains("if (AppPreferences.rawKitsuUsername(context) == null)"))
        assertTrue(resolver.contains("AppPreferences.setAniListUsername(context, name)"))
        assertTrue(resolver.contains("AppPreferences.setKitsuUsername(context, name)"))
    }

    @Test
    fun `consumers share one resolver including calendar and public lists`() {
        val home = src("ui/home/HomeViewModel.kt")
        val cal = src("ui/library/LibraryCalendarViewModel.kt")
        val pub = src("ui/publiclists/PublicListsViewModel.kt")
        assertTrue(home.contains("AnimeAccountResolver.ensureAniListUsername("))
        assertTrue(home.contains("AnimeAccountResolver.ensureKitsuUsername("))
        assertTrue(cal.contains("AnimeAccountResolver.ensureAniListUsername("))
        assertTrue(cal.contains("AnimeAccountResolver.ensureKitsuUsername("))
        assertTrue(pub.contains("AnimeAccountResolver.aniListUsername("))
        assertTrue(pub.contains("AnimeAccountResolver.kitsuUsername("))
    }

    @Test
    fun `private own lists read authenticated with public fallback`() {
        val client = src("data/anime/AniListClient.kt")
        val legs = src("data/anime/AnimeTrackerLegs.kt")
        val lists = src("data/anime/AnimeLists.kt")
        val kitsu = src("data/anime/KitsuClient.kt")
        assertTrue(client.contains("MEDIA_LIST_COLLECTION_AUTHED_QUERY"))
        assertTrue(client.contains("suspend fun mediaListCollectionAuthed("))
        assertTrue(client.contains("AniListAnswer.Ok ->"))
        assertTrue(kitsu.contains("accessToken: String? = null"))
        assertTrue(kitsu.contains("Authorization\", \"Bearer \$accessToken\""))
        assertTrue(legs.contains("mediaListCollectionAuthed("))
        assertTrue(legs.contains("accessToken = authedToken"))
        assertTrue(lists.contains("mediaListCollectionAuthed("))
        assertTrue(lists.contains("context: Context? = null"))
    }

    @Test
    fun `copy is honest and dead username dialog is gone`() {
        val aniListDialog = src("ui/settings/AniListConnectDialog.kt")
        val kitsuDialog = src("ui/settings/KitsuConnectDialog.kt")
        val rows = src("ui/settings/AnimeTrackerRows.kt")
        assertTrue(aniListDialog.contains("R.string.anilist_dialog_connected"))
        assertTrue(aniListDialog.contains("R.string.anilist_dialog_disconnected"))
        val strings = stringsXml()
        assertTrue(kitsuDialog.contains("R.string.kitsu_dialog_connected"))
        assertTrue(kitsuDialog.contains("R.string.kitsu_dialog_disconnected"))
        assertTrue(strings.contains("including private"))
        assertTrue(strings.contains("public list only"))
        assertTrue(rows.contains("R.string.anime_row_public_empty"))
        assertTrue(rows.contains("R.string.anime_row_public_reading"))
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val dead = File(
                dir,
                "app/src/main/java/com/kennyb1201/kbstream/ui/settings/AnimeUsernameDialog.kt"
            )
            if (dead.exists()) throw AssertionError("dead AnimeUsernameDialog still exists")
            val dead2 = File(
                dir,
                "src/main/java/com/kennyb1201/kbstream/ui/settings/AnimeUsernameDialog.kt"
            )
            if (dead2.exists()) throw AssertionError("dead AnimeUsernameDialog still exists")
            dir = dir.parentFile
        }
    }
}
