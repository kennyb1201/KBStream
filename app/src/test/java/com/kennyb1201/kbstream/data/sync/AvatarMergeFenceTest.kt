package com.kennyb1201.kbstream.data.sync

import com.kennyb1201.kbstream.data.reporting.AvatarRenderDiagnostics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AvatarMergeFenceTest {

    @Test
    fun `remote winner without avatar fields keeps local non-null avatar`() {
        val merged = ProfileMergeRules.avatarFor(
            chosen = ProfileMergeRules.TAKE_REMOTE,
            localCustomAvatarUrl = "https://cdn.example/a.jpg",
            localAvatarData = "data:image/jpeg;base64,AAAA",
            remoteCustomAvatarUrl = null,
            remoteAvatarData = null,
            remoteAvatarClearedAtMs = 0L,
            remoteAvatarDataClearedAtMs = 0L
        )
        assertEquals("https://cdn.example/a.jpg", merged.first)
        assertEquals("data:image/jpeg;base64,AAAA", merged.second)
    }

    @Test
    fun `explicit remote URL clear stamp clears only the URL field`() {
        val merged = ProfileMergeRules.avatarFor(
            chosen = ProfileMergeRules.TAKE_REMOTE,
            localCustomAvatarUrl = "https://cdn.example/a.jpg",
            localAvatarData = "data:image/jpeg;base64,AAAA",
            remoteCustomAvatarUrl = null,
            remoteAvatarData = null,
            remoteAvatarClearedAtMs = 123L,
            remoteAvatarDataClearedAtMs = 0L
        )
        assertNull(merged.first)
        assertEquals(
            "the URL clear leaves the independently stamped data field alone",
            "data:image/jpeg;base64,AAAA",
            merged.second
        )
    }

    @Test
    fun `newer remote avatar value wins over local`() {
        val merged = ProfileMergeRules.avatarFor(
            chosen = ProfileMergeRules.TAKE_REMOTE,
            localCustomAvatarUrl = "https://cdn.example/old.jpg",
            localAvatarData = null,
            remoteCustomAvatarUrl = "https://cdn.example/new.jpg",
            remoteAvatarData = "data:image/jpeg;base64,BBBB",
            remoteAvatarClearedAtMs = 0L,
            remoteAvatarDataClearedAtMs = 0L
        )
        assertEquals("https://cdn.example/new.jpg", merged.first)
        assertEquals("data:image/jpeg;base64,BBBB", merged.second)
    }

    @Test
    fun `data clear stamp leaves the remote URL alone`() {
        val merged = ProfileMergeRules.avatarFor(
            chosen = ProfileMergeRules.TAKE_REMOTE,
            localCustomAvatarUrl = "https://cdn.example/a.jpg",
            localAvatarData = "data:image/jpeg;base64,AAAA",
            remoteCustomAvatarUrl = null,
            remoteAvatarData = null,
            remoteAvatarClearedAtMs = 0L,
            remoteAvatarDataClearedAtMs = 99L
        )
        assertEquals("https://cdn.example/a.jpg", merged.first)
        assertNull(merged.second)
    }

    @Test
    fun `local winner keeps both local avatar fields`() {
        val merged = ProfileMergeRules.avatarFor(
            chosen = ProfileMergeRules.KEEP_LOCAL,
            localCustomAvatarUrl = "https://cdn.example/a.jpg",
            localAvatarData = "data:image/jpeg;base64,AAAA",
            remoteCustomAvatarUrl = "https://cdn.example/b.jpg",
            remoteAvatarData = "data:image/jpeg;base64,BBBB",
            remoteAvatarClearedAtMs = 1L,
            remoteAvatarDataClearedAtMs = 1L
        )
        assertEquals("https://cdn.example/a.jpg", merged.first)
        assertEquals("data:image/jpeg;base64,AAAA", merged.second)
    }

    @Test
    fun `avatar decode outcomes are accumulated in the diagnostics line`() {
        AvatarRenderDiagnostics.resetForTest()
        AvatarRenderDiagnostics.recordSuccess("url")
        AvatarRenderDiagnostics.recordError("data")
        AvatarRenderDiagnostics.recordRetry()
        val line = AvatarRenderDiagnostics.line()
        assertTrue(line, line.contains("url=ok:1/fail:0"))
        assertTrue(line, line.contains("data=ok:0/fail:1"))
        assertTrue(line, line.contains("fallback:1"))
        assertTrue(line, line.contains("retry:1"))
    }
}
