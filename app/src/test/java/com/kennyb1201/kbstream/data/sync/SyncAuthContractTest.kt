package com.kennyb1201.kbstream.data.sync

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Source/security pins for Google sign-in, sync-password gate and TV pairing. */
class SyncAuthContractTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("not found walking up from user.dir: $relative")
    }

    private fun source(relative: String): String = repoFile(relative).readText()

    private fun String.slice(startMarker: String, endMarker: String): String {
        val start = indexOf(startMarker)
        if (start < 0) return ""
        val end = indexOf(endMarker, start + startMarker.length)
        return if (end < 0) substring(start) else substring(start, end)
    }

    private val sync = source(
        "app/src/main/java/com/kennyb1201/kbstream/data/sync/SupabaseSync.kt"
    )
    private val gradle = source("app/build.gradle.kts")
    private val workflow = source(".github/workflows/build.yml")
    private val function = source("supabase/functions/tv-pairing/index.ts")
    private val sql = source("docs/supabase_tv_pairing.sql")
    private val rlsVerify = source("docs/supabase_rls_verify.sql")
    private val gateUi = source(
        "app/src/main/java/com/kennyb1201/kbstream/ui/sync/SyncPasswordGateHost.kt"
    )
    private val controls = source(
        "app/src/main/java/com/kennyb1201/kbstream/ui/sync/AccountAuthControls.kt"
    )
    private val pairingUi = source(
        "app/src/main/java/com/kennyb1201/kbstream/ui/sync/TvPairing.kt"
    )
    private val googleClient = source(
        "app/src/main/java/com/kennyb1201/kbstream/data/sync/GoogleSignIn.kt"
    )
    private val pairingClient = source(
        "app/src/main/java/com/kennyb1201/kbstream/data/sync/TvPairingClient.kt"
    )

    @Test
    fun `google client id is public build config and blank is allowed`() {
        assertTrue(gradle.contains("buildConfigField(\"String\", \"GOOGLE_WEB_CLIENT_ID\""))
        assertTrue(gradle.contains("buildConfigField(\"Boolean\", \"TV_PAIRING_ENABLED\""))
        val secretFields = Regex(
            "buildConfigField\\(\\s*\"String\",\\s*\"([A-Z_]*SECRET[A-Z_]*)\""
        ).findAll(gradle).map { it.groupValues[1] }.toList()
        assertTrue("no *SECRET* BuildConfig field: $secretFields", secretFields.isEmpty())
        assertTrue(workflow.contains("GOOGLE_WEB_CLIENT_ID: \${{ secrets.GOOGLE_WEB_CLIENT_ID }}"))
        assertTrue(workflow.contains("TV_PAIRING_ENABLED: \${{ vars.TV_PAIRING_ENABLED }}"))
        assertFalse(
            "google client secret never enters CI env",
            workflow.contains("GOOGLE_WEB_CLIENT_SECRET") ||
                workflow.contains("GOOGLE_CLIENT_SECRET")
        )
    }

    @Test
    fun `google ui is gated on blank config and tv flag`() {
        assertTrue(controls.contains("if (!SupabaseSync.isGoogleConfigured()) return"))
        assertTrue(pairingUi.contains("if (!SupabaseSync.isTvPairingConfigured()) return"))
        assertTrue(sync.contains("fun isGoogleConfigured()"))
        assertTrue(sync.contains("BuildConfig.GOOGLE_WEB_CLIENT_ID"))
        assertTrue(sync.contains("BuildConfig.TV_PAIRING_ENABLED"))
    }

    @Test
    fun `sync password update happens before keyring creation`() {
        val create = sync.slice(
            "suspend fun resolvePostAuthGateCreate(",
            "suspend fun resolvePostAuthGateUnlock("
        )
        val updateAt = create.indexOf("c.auth.updateUser")
        val keyringAt = create.indexOf("createFirstSecretKeyRing(context, password)")
        assertTrue("updateUser present", updateAt > 0)
        assertTrue("keyring creation present", keyringAt > updateAt)
        assertTrue(
            "failure before keyring creation is retryable and leaves the gate up",
            create.contains("if (!updated) {") &&
                create.indexOf("if (!updated) {") < keyringAt
        )
        assertTrue(
            "no keyring row is written before updateUser",
            create.indexOf("postKeyRingRow") == -1
        )
    }

    @Test
    fun `external sign-ins share one post-auth gate`() {
        for (entry in listOf(
            "signInWithGoogleIdToken",
            "verifyEmailOtp",
            "completeTvPairingSignIn"
        )) {
            assertTrue("$entry exists", sync.contains("fun $entry("))
        }
        assertTrue(sync.contains("finishExternalSignIn(context, SyncAuthRules.Method.GOOGLE)"))
        assertTrue(sync.contains("finishExternalSignIn(context, SyncAuthRules.Method.OTP)"))
        assertTrue(sync.contains("finishExternalSignIn(context, SyncAuthRules.Method.PAIRING)"))
        assertTrue(sync.contains("SyncAuthRules.gateDecision("))
        assertTrue(sync.contains("PostAuthGate.CreateSyncPassword"))
        assertTrue(sync.contains("PostAuthGate.Unlock"))
    }

    @Test
    fun `nonce is hashed for google and raw for supabase`() {
        assertTrue(googleClient.contains("setNonce(nonce.hashedHex)"))
        assertTrue(googleClient.contains("Result.Success(token, nonce.raw)"))
        assertTrue(sync.contains("nonce = rawNonce"))
        assertTrue(googleClient.contains("GetSignInWithGoogleOption.Builder"))
        assertTrue(googleClient.contains("GetCredentialCancellationException"))
        assertTrue(googleClient.contains("Result.Cancelled"))
        assertFalse("no browser OAuth on phone", googleClient.contains("signInWith(Google)"))
    }

    @Test
    fun `auth state carries method and linking summary but email stays the display id`() {
        assertTrue(sync.contains("val method: String = SyncAuthRules.Method.EMAIL.word"))
        assertTrue(sync.contains("val hasPassword: Boolean = true"))
        assertTrue(sync.contains("val hasGoogle: Boolean = false"))
        assertTrue(sync.contains("val googleEmail: String? = null"))
        assertTrue(sync.contains("val emptyAccountNotice: Boolean = false"))
        assertTrue(sync.contains("linkIdentityWithIdToken"))
        assertTrue(sync.contains("unlinkIdentity"))
        assertTrue(sync.contains("Set a sync password before unlinking Google."))
    }

    @Test
    fun `diagnostics line has only the agreed words`() {
        assertTrue(sync.contains("SyncAuthRules.authLine(lastAuthMethod, lastRingWord, lastLinkWord)"))
        val diagnostics = source(
            "app/src/main/java/com/kennyb1201/kbstream/data/reporting/Diagnostics.kt"
        )
        assertTrue(diagnostics.contains("report.appendLine(SupabaseSync.authDiagnosticsLine())"))
        val authRules = source(
            "app/src/main/java/com/kennyb1201/kbstream/data/sync/SyncAuthRules.kt"
        )
        assertTrue(
            authRules.contains("auth method=\${method.word} ring=\$ring link=\${link.word}")
        )
    }

    @Test
    fun `exact ui copy is present`() {
        val strings = source("app/src/main/res/values/strings.xml")
        listOf(
            "sync_password_create_title" to "SET A SYNC PASSWORD",
            "sync_password_unlock_title" to "UNLOCK YOUR KEYS",
            "sync_password_not_now" to "NOT NOW",
            "empty_account_notice_title" to "New KBStream account"
        ).forEach { (key, copy) ->
            assertTrue("gate key missing: $key", gateUi.contains("R.string.$key"))
            assertTrue("gate copy missing: $copy", strings.contains(copy))
        }
        listOf(
            "This password encrypts your synced keys and connected services. Google signs ",
            "Enter your sync password to unlock your keys on this device. This is not your ",
            "Sync will work, but your connected services and API keys ",
            "This Google account created a new, empty KBStream account."
        ).forEach { copy ->
            assertTrue("gate copy missing: $copy", strings.contains(copy))
        }
        assertTrue(
            "the gate reads its long copy from resources",
            gateUi.contains("R.string.sync_password_create_body") &&
                gateUi.contains("R.string.sync_password_unlock_body") &&
                gateUi.contains("R.string.sync_password_skip_consequence") &&
                gateUi.contains("R.string.empty_account_notice_body")
        )
        assertTrue(controls.contains("R.string.sync_continue_with_google"))
        assertTrue(controls.contains("R.string.sync_google_note"))
        assertFalse(controls.contains("CONTINUE WITH GOOGLE"))
        assertFalse(controls.contains("Use the same email as your existing KBStream account"))
        assertTrue(pairingUi.contains("R.string.tv_pairing_google_button"))
        assertTrue(pairingUi.contains("R.string.tv_pairing_body"))
        assertTrue(pairingUi.contains("R.string.tv_pairing_approve_title"))
        assertTrue(pairingUi.contains("R.string.setup_approve"))
        assertTrue(pairingUi.contains("R.string.setup_deny"))
        listOf(
            "SIGN IN WITH GOOGLE",
            "Scan with your phone, or open KBStream on your phone",
            "Sign in the TV as ",
            "APPROVE",
            "DENY"
        ).forEach { copy ->
            assertTrue("pairing copy missing: $copy", strings.contains(copy))
        }
        val tvSync = source(
            "app/src/main/java/com/kennyb1201/kbstream/ui/settings/SyncSection.kt"
        )
        val mobileSettings = source(
            "app/src/main/java/com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt"
        )
        listOf("sync_sign_in_methods", "sync_email_password_line", "sync_unlink_google")
            .forEach { key ->
                assertTrue("TV sync method row missing $key", tvSync.contains("R.string.$key"))
            }
        listOf(
            "SIGN-IN METHODS" to "sync_sign_in_methods",
            "Email + password: " to "sync_email_password_line",
            "UNLINK GOOGLE" to "sync_unlink_google"
        ).forEach { (copy, key) ->
            assertTrue("sync method copy missing: $copy", strings.contains(copy))
            assertTrue(
                "phone settings lost: $copy",
                mobileSettings.contains(copy) || mobileSettings.contains("R.string.$key")
            )
        }
        assertTrue(
            mobileSettings.contains("LINK GOOGLE") ||
                mobileSettings.contains("R.string.settings_link_google") ||
                mobileSettings.contains("R.string.sync_link_google")
        )
        val mobileOnboarding = source(
            "app/src/main/java/com/kennyb1201/kbstream/ui/mobile/OnboardingScreenMobile.kt"
        )
        assertTrue(mobileOnboarding.contains("ForgotPasswordControl"))
        assertTrue(mobileOnboarding.contains("PhoneGoogleSignInControl"))
    }

    @Test
    fun `pairing secret is hashed at create and claim requires the secret`() {
        assertTrue(googleClient.isNotBlank())
        val authRules = source(
            "app/src/main/java/com/kennyb1201/kbstream/data/sync/SyncAuthRules.kt"
        )
        assertTrue(authRules.contains("pairingSecretHash"))
        assertTrue(controls.isNotBlank())
        assertTrue(function.contains("secret_hash"))
        assertTrue(function.contains("constantTimeEqual(presentedHash, row.secret_hash)"))
        assertTrue(function.contains("&status=eq.approved&secret_hash=eq."))
        assertTrue(function.contains("Prefer: \"return=representation\""))
        assertTrue(function.contains("method: \"DELETE\", headers: { Prefer: \"return=representation\" }"))
        val ttl = Regex("TTL_MS\\s*=\\s*([^;]+)").find(function)?.groupValues?.get(1).orEmpty()
        assertTrue("TTL is five minutes: $ttl", ttl.contains("5 * 60 * 1000"))
        assertTrue(function.contains("action === \"approve\""))
        assertTrue(function.contains("userFromRequest"))
        assertTrue(function.contains("/auth/v1/admin/generate_link"))
        assertTrue(function.contains("rateLimited("))
        assertFalse("function never logs", function.contains("console.log"))
        assertFalse("function never copies refresh tokens", function.contains("refresh_token"))
        assertFalse("client logs nothing", pairingClient.contains("Log."))
        assertFalse("pairing ui logs nothing", pairingUi.contains("Log."))
        assertFalse("google client logs nothing", googleClient.contains("Log."))
    }

    @Test
    fun `tv pairing table is RLS on with no client policies`() {
        assertTrue(sql.contains("alter table public.tv_pairing enable row level security"))
        assertTrue(sql.contains("revoke all on table public.tv_pairing from anon, authenticated"))
        assertFalse("no create policy for tv_pairing", sql.contains("create policy"))
        assertTrue(rlsVerify.contains("from tv_pairing"))
        assertTrue(rlsVerify.contains("no_policies"))
    }

    @Test
    fun `privacy and owner docs mention google, sync password, pairing and otp`() {
        val privacy = source("PRIVACY.md")
        assertTrue(privacy.contains("Effective date:** 16 December 2026"))
        assertTrue(privacy.contains("sync password"))
        assertTrue(privacy.contains("Google sign-in"))
        assertTrue(privacy.contains("tv_pairing"))
        assertTrue(privacy.contains("6-digit email"))
        assertTrue(privacy.contains("Google-created accounts have a sync\n    password"))
        val checks = source("docs/release_checks.md")
        for (step in listOf("O1", "O2", "O3", "O4", "O5", "O6", "O7")) {
            assertTrue("owner step $step missing", checks.contains("**$step"))
        }
        assertTrue(checks.contains("Field checks (narrow diagnostics"))
        val rotation = source("docs/key_rotation.md")
        assertTrue(rotation.contains("GOOGLE_WEB_CLIENT_ID"))
        assertTrue(rotation.contains("GOOGLE_WEB_CLIENT_SECRET"))
        val deletePage = source("docs/delete-account.html")
        assertTrue(deletePage.contains("sync password"))
    }
}
