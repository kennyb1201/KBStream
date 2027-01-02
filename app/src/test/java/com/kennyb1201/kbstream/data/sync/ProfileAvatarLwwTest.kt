package com.kennyb1201.kbstream.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * D2 per-field avatar LWW behavior. URL and data each order their own set/clear
 * events, so a newer set wins after a clear, a newer clear wins after a set,
 * and one field's event never erases the other field.
 */
class ProfileAvatarLwwTest {

    private fun mergeUrl(
        localUrl: String?,
        remoteUrl: String?,
        localSet: Long,
        remoteSet: Long,
        localClear: Long,
        remoteClear: Long,
        chosen: String = ProfileMergeRules.KEEP_LOCAL,
        localData: String? = null,
        remoteData: String? = null
    ): Pair<String?, String?> = ProfileMergeRules.avatarFor(
        chosen = chosen,
        localCustomAvatarUrl = localUrl,
        localAvatarData = localData,
        remoteCustomAvatarUrl = remoteUrl,
        remoteAvatarData = remoteData,
        localAvatarSetAtMs = localSet,
        remoteAvatarSetAtMs = remoteSet,
        localAvatarClearedAtMs = localClear,
        remoteAvatarClearedAtMs = remoteClear
    )

    @Test
    fun `clear then a newer set wins`() {
        val merged = mergeUrl(
            localUrl = null,
            remoteUrl = "https://cdn.example/new.jpg",
            localSet = 0L,
            remoteSet = 300L,
            localClear = 200L,
            remoteClear = 0L,
            chosen = ProfileMergeRules.KEEP_LOCAL
        )
        assertEquals("https://cdn.example/new.jpg", merged.first)
    }

    @Test
    fun `set then a newer clear wins`() {
        val merged = mergeUrl(
            localUrl = "https://cdn.example/old.jpg",
            remoteUrl = null,
            localSet = 200L,
            remoteSet = 0L,
            localClear = 0L,
            remoteClear = 300L,
            chosen = ProfileMergeRules.KEEP_LOCAL
        )
        assertNull(merged.first)
    }

    @Test
    fun `a URL clear and later URL set preserve the other field`() {
        val merged = mergeUrl(
            localUrl = "https://cdn.example/old.jpg",
            remoteUrl = null,
            localSet = 200L,
            remoteSet = 0L,
            localClear = 0L,
            remoteClear = 300L,
            chosen = ProfileMergeRules.KEEP_LOCAL,
            localData = "data:image/jpeg;base64,LOCAL",
            remoteData = "data:image/jpeg;base64,REMOTE"
        )
        assertNull("newer URL clear wins", merged.first)
        assertEquals(
            "the untouched avatar data field survives the URL clear",
            "data:image/jpeg;base64,LOCAL",
            merged.second
        )
    }

    @Test
    fun `a URL set and later URL clear preserve the other field`() {
        val merged = mergeUrl(
            localUrl = null,
            remoteUrl = "https://cdn.example/new.jpg",
            localSet = 0L,
            remoteSet = 300L,
            localClear = 200L,
            remoteClear = 0L,
            chosen = ProfileMergeRules.KEEP_LOCAL,
            localData = "data:image/jpeg;base64,LOCAL",
            remoteData = "data:image/jpeg;base64,REMOTE"
        )
        assertEquals("https://cdn.example/new.jpg", merged.first)
        assertEquals(
            "the untouched avatar data field survives the URL set",
            "data:image/jpeg;base64,LOCAL",
            merged.second
        )
    }

    @Test
    fun `data field has its own set and clear ordering`() {
        val cleared = ProfileMergeRules.avatarFor(
            chosen = ProfileMergeRules.KEEP_LOCAL,
            localCustomAvatarUrl = "https://cdn.example/keep.jpg",
            localAvatarData = "data:image/jpeg;base64,OLD",
            remoteCustomAvatarUrl = "https://cdn.example/keep.jpg",
            remoteAvatarData = null,
            localAvatarDataSetAtMs = 100L,
            remoteAvatarDataClearedAtMs = 300L
        )
        assertEquals("other field preserved on data clear", "https://cdn.example/keep.jpg", cleared.first)
        assertNull("newer data clear wins", cleared.second)

        val setAgain = ProfileMergeRules.avatarFor(
            chosen = ProfileMergeRules.TAKE_REMOTE,
            localCustomAvatarUrl = "https://cdn.example/keep.jpg",
            localAvatarData = null,
            remoteCustomAvatarUrl = "https://cdn.example/keep.jpg",
            remoteAvatarData = "data:image/jpeg;base64,NEW",
            localAvatarDataClearedAtMs = 200L,
            remoteAvatarDataSetAtMs = 300L
        )
        assertEquals("https://cdn.example/keep.jpg", setAgain.first)
        assertEquals("newer data set wins after clear", "data:image/jpeg;base64,NEW", setAgain.second)
    }

    @Test
    fun `scoped local mutator source keeps the other field markers`() {
        val source = java.io.File(
            System.getProperty("user.dir") ?: ".",
            "app/src/main/java/com/kennyb1201/kbstream/data/sync/ProfileManager.kt"
        ).let { direct ->
            if (direct.isFile) direct else {
                var dir: java.io.File? = java.io.File(System.getProperty("user.dir") ?: ".").absoluteFile
                var found: java.io.File? = null
                while (dir != null && found == null) {
                    listOf("", "app/").forEach { prefix ->
                        val candidate = java.io.File(
                            dir,
                            "${prefix}src/main/java/com/kennyb1201/kbstream/data/sync/ProfileManager.kt"
                        )
                        if (candidate.isFile) found = candidate
                    }
                    dir = dir.parentFile
                }
                found ?: error("ProfileManager.kt not found")
            }
        }.readText()
        val setUrl = source.substringAfter("fun setCustomAvatar(").substringBefore("fun setAvatarData(")
        assertEquals(
            "setting the URL removes only its own clear marker",
            1,
            Regex("editor\\.remove\\(profileAvatarClearedKey\\(profileId\\)\\)").findAll(setUrl).count()
        )
        assertEquals(
            "setting the URL must not remove the data clear marker",
            0,
            Regex("editor\\.remove\\(profileAvatarDataClearedKey\\(profileId\\)\\)").findAll(setUrl).count()
        )
        val setData = source.substringAfter("fun setAvatarData(").substringBefore("fun importAvatarImage(")
        assertEquals(
            "setting data removes only the data clear marker",
            1,
            Regex("editor\\.remove\\(profileAvatarDataClearedKey\\(profileId\\)\\)").findAll(setData).count()
        )
    }
}
