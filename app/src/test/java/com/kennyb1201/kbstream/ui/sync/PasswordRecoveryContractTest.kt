package com.kennyb1201.kbstream.ui.sync

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** F5 of the 2026-12-16 spec: password reset, recovery landing, keyring re-wrap. */
class PasswordRecoveryContractTest {

    @Test
    fun `recovery link parser accepts token fragments and reports errors`() {
        val ok = PasswordRecoveryLinkRules.parse(
            "kbstream://auth/recovery#access_token=abc&refresh_token=def&type=recovery"
        )
        assertNotNull(ok)
        assertEquals("abc", ok!!.accessToken)
        assertEquals("def", ok.refreshToken)
        assertNull(ok.error)

        val expired = PasswordRecoveryLinkRules.parse(
            "kbstream://auth/recovery?error_description=Email+link+is+invalid"
        )
        assertNotNull(expired)
        assertNull(expired!!.accessToken)
        assertNotNull(expired.error)

        assertNull(PasswordRecoveryLinkRules.parse("kbstream://oauth/anilist?code=x"))
    }

    @Test
    fun `reset request is generic and rate limited`() {
        val src = src("data/sync/SupabaseSync.kt")
        assertTrue(src.contains("RESET_GENERIC_MESSAGE"))
        assertTrue(src.contains("resetPasswordForEmail("))
        assertTrue(src.contains("kbstream://auth/recovery"))
        assertTrue(src.contains("resetCooldownRemainingMs("))
        assertTrue(src.contains("One request per minute") || src.contains("before asking again"))
        assertFalse(src.contains("No account found"))
    }

    @Test
    fun `manifest and shell route the recovery deep link`() {
        val manifest = repoFile("app/src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android:host=\"auth\""))
        assertTrue(manifest.contains("android:pathPrefix=\"/recovery\""))
        val activity = src("MainActivity.kt")
        assertTrue(activity.contains("PasswordRecovery.offerLink("))
        assertTrue(activity.contains("PasswordRecoveryHost()"))
    }

    @Test
    fun `password change and reset rewrap the same DEK and never loop the notice`() {
        val src = src("data/sync/SupabaseSync.kt")
        assertTrue(src.contains("completePasswordRecovery("))
        assertTrue(src.contains("changePassword("))
        assertTrue(src.contains("wrapSameDekUnderNewPassword("))
        assertTrue(src.contains("postKeyRingWithToken("))
        assertTrue(src.contains("authUpdateUser("))
        val prompt = src("ui/sync/SyncRingUnlockPrompt.kt")
        assertFalse(prompt.contains("Sign out in Settings, then sign in again"))
        assertTrue(prompt.contains("R.string.sync_ring_reconnect_body"))
        assertTrue(
            "the fresh-start sentence stays in resources",
            repoFile("app/src/main/res/values/strings.xml").readText().contains("Start fresh?")
        )
        assertTrue(prompt.contains("SupabaseSync.startFreshSecretKeyRing(context, password)"))
    }

    @Test
    fun `forgot and change controls are on settings, mobile and onboarding`() {
        assertTrue(src("ui/settings/SyncSection.kt").contains("ForgotPasswordControl("))
        assertTrue(src("ui/settings/SyncSection.kt").contains("ChangePasswordControl("))
        assertTrue(src("ui/mobile/SettingsScreenMobile.kt").contains("ForgotPasswordControl("))
        assertTrue(src("ui/mobile/SettingsScreenMobile.kt").contains("ChangePasswordControl("))
        assertTrue(src("ui/onboarding/OnboardingScreen.kt").contains("ForgotPasswordControl("))
    }

    private fun src(rel: String): String =
        repoFile("app/src/main/java/com/kennyb1201/kbstream/$rel").readText()

    private fun repoFile(rel: String): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, rel)
            if (candidate.isFile) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("file $rel not found")
    }
}
