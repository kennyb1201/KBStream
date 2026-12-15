package com.kennyb1201.kbstream.data.tvdb

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The user TVDB key's verify / status / fallback rules (spec 2026-12-14, F1).
 *
 * The pure half pins the digest the verdict is remembered under. The rest pins
 * the properties that only exist across files: that a refused user pair falls
 * back to the app's key with no PIN, that the fallback and the park window are
 * flushed when the pair changes, that the probe keeps no token, that the
 * Settings row shows Working / Rejected / Checking, and that no log line ever
 * carries a value.
 */
class TvdbKeyFallbackContractTest {

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    val file = File(candidate, relative)
                    if (file.isFile) return file.readText()
                    throw AssertionError("source missing: ${file.absolutePath}")
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private val client by lazy { source(TVDB_API_CLIENT) }
    private val prefs by lazy { source(APP_PREFERENCES) }
    private val settings by lazy { source(TV_SETTINGS_SCREEN) }
    private val config by lazy { source(TVDB_CONFIG) }
    private val credentials by lazy { source(TVDB_CREDENTIALS) }

    // ── The digest ──────────────────────────────────────────────────────

    @Test
    fun `the fingerprint changes with the key and with the pin, and carries neither`() {
        val a = tvdbCredentialsFingerprint("key-one", "1234")
        assertEquals(
            "the same pair always digests the same",
            a,
            tvdbCredentialsFingerprint(" key-one ", "1234")
        )
        assertNotEquals(
            "a replaced key is a different pair, so it reads as unchecked",
            a,
            tvdbCredentialsFingerprint("key-two", "1234")
        )
        assertNotEquals(
            "a replaced PIN is a different pair too",
            a,
            tvdbCredentialsFingerprint("key-one", "5678")
        )
        assertEquals("the digest is a full SHA-256", 64, a.length)
        assertFalse("the key never appears in the digest", a.contains("key-one"))
        assertFalse("the PIN never appears in the digest", a.contains("1234"))
    }

    @Test
    fun `only a typed key or PIN is a user pair`() {
        assertTrue(
            TvdbCredentials("own", "", TvdbKeyLeg.USER).isUser
        )
        assertFalse(
            "the app's key with no PIN is the built-in leg",
            TvdbCredentials("built", "", TvdbKeyLeg.BUILTIN).isUser
        )
        assertEquals(
            "the built-in leg is the app's key with NO pin",
            "built",
            TvdbCredentials("built", "", TvdbKeyLeg.BUILTIN).apiKey
        )
        assertTrue(
            "a PIN on the app's key is still something the viewer typed",
            TvdbCredentials("built", "9999", TvdbKeyLeg.USER).isUser
        )
    }

    // ── Fallback ────────────────────────────────────────────────────────

    @Test
    fun `a refused user pair falls back to the app's key with no pin`() {
        assertTrue(
            "the built-in leg is built with an empty PIN",
            client.contains("val builtIn = TvdbCredentials(TvdbConfig.apiKey, \"\", TvdbKeyLeg.BUILTIN)")
        )
        assertTrue(
            "only a 400/401/403 refusal, and only for a user pair, triggers it",
            client.contains("if (outcome is LoginOutcome.Rejected && creds.isUser && !usedFallback)") &&
                client.contains("tvdbLoginRejectedCode(response.code) ->")
        )
        assertTrue(
            "the refusal class is 400/401/403",
            tvdbLoginRejectedCode(400) &&
                tvdbLoginRejectedCode(401) &&
                tvdbLoginRejectedCode(403)
        )
        listOf(0, 200, 429, 500, 502, 503).forEach { code ->
            assertFalse(
                "$code is not a credential refusal, so it takes no verdict and no fallback",
                tvdbLoginRejectedCode(code)
            )
        }
        assertTrue(
            "the refusal is remembered for this pair, so later logins skip it",
            client.contains("fallbackFingerprint = creds.fingerprint") &&
                client.contains("creds.isUser && fallbackFingerprint == creds.fingerprint")
        )
        assertTrue(
            "the fallback retries with the built-in pair",
            client.contains("outcome = requestLogin(builtIn.apiKey, builtIn.pin)")
        )
        assertTrue(
            "the remembered refusal dies when the pair changes",
            client.contains("if (fallbackFingerprint != null && fallbackFingerprint != creds.fingerprint)")
        )
    }

    @Test
    fun `the login line names only the leg, the fallback and the HTTP code`() {
        val line = client.substringAfter("val token = (outcome as? LoginOutcome.Token)?.value")
            .substringBefore("if (token.isNullOrEmpty())")
        assertTrue("the leg is named", line.contains("user") && line.contains("builtin"))
        assertTrue("the fallback is named", line.contains("fallback="))
        assertTrue("the HTTP code is named", line.contains("http=\${outcome.code}"))
        assertTrue(
            "the outcomes carry the HTTP code (0 = no answer)",
            client.contains("val code: Int") &&
                client.contains("data class Rejected(override val code: Int) : LoginOutcome") &&
                client.contains("data class Failed(override val code: Int) : LoginOutcome") &&
                client.contains("LoginOutcome.Failed(0)")
        )
        assertFalse(
            "no key, PIN or digest may be printed: $line",
            line.contains("apiKey") || line.contains(".pin") || line.contains("fingerprint")
        )
    }

    @Test
    fun `a 400 user login falls back to builtin and records Rejected`() {
        // 400, 401 and 403 all become LoginOutcome.Rejected in requestLogin,
        // which is the outcome the fallback and the probe verdict both read.
        val request = client.substringAfter("private suspend fun requestLogin(")
            .substringBefore("suspend fun probe(")
        assertTrue(
            "a 400 is classified as Rejected at the login itself",
            request.contains("tvdbLoginRejectedCode(response.code) ->") &&
                request.contains("LoginOutcome.Rejected(response.code)")
        )
        assertTrue(
            "the probe turns Rejected into the Rejected verdict",
            client.substringAfter("suspend fun probe(").substringBefore("private suspend fun login(")
                .contains("is LoginOutcome.Rejected -> TvdbProbeResult.REJECTED")
        )
        assertTrue(
            "a rejected user pair records the Rejected verdict and falls back",
            client.contains("AppPreferences.markTvdbRejected(context, creds.fingerprint)") &&
                client.contains("AppPreferences.markTvdbRejected(context, builtIn.fingerprint)") &&
                client.contains("fallbackFingerprint = creds.fingerprint")
        )
    }

    @Test
    fun `a transport failure records nothing and falls back to nothing`() {
        val request = client.substringAfter("private suspend fun requestLogin(")
            .substringBefore("suspend fun probe(")
        assertTrue(
            "a transport failure is Failed(0), not Rejected",
            request.contains("LoginOutcome.Failed(0)") &&
                !request.substringAfter("getOrElse { error ->")
                    .substringBefore("}")
                    .contains("Rejected")
        )
        assertTrue(
            "the probe answers UNREACHABLE, which records no verdict",
            client.substringAfter("suspend fun probe(").substringBefore("private suspend fun login(")
                .contains("is LoginOutcome.Failed -> TvdbProbeResult.UNREACHABLE")
        )
        val mark = client.substringAfter("if (builtIn.apiKey.isNotBlank() && usedLeg == TvdbKeyLeg.BUILTIN) {")
            .substringBefore("val token = (outcome")
        assertTrue(
            "a failed login records no verdict",
            mark.contains("is LoginOutcome.Failed -> Unit")
        )
    }

    @Test
    fun `the probe keeps no token and does not move the park window`() {
        val request = client.substringAfter("private suspend fun requestLogin(")
            .substringBefore("suspend fun probe(")
        assertFalse("requestLogin must not cache a token", request.contains("memoryToken ="))
        assertFalse("requestLogin must not park the leg", request.contains("parkedUntilMs ="))
        assertTrue("probe goes through the same request as login", client.contains("when (requestLogin(apiKey, pin))"))
        assertFalse("the credentials object never logs anything", credentials.contains("Log."))
    }

    @Test
    fun `a key or PIN change flushes memory, the stored token, the park window and the fallback`() {
        val forget = client.substringAfter("fun forgetSession(context: Context) {")
            .substringBefore("// ── Reads")
        assertTrue("memory token", forget.contains("memoryToken = null"))
        assertTrue("park window", forget.contains("parkedUntilMs = 0L"))
        assertTrue("fallback marker", forget.contains("fallbackFingerprint = null"))
        assertTrue("stored token", forget.contains("TvdbTokenStore(context.applicationContext).clear()"))
        val keyCommit = settings.substringAfter("val commitTvdbKey: (String) -> Unit = { value ->")
            .substringBefore("TvdbKeyFieldCard(")
        assertTrue("saving a key forgets the session", keyCommit.contains("TvdbApiClient.forgetSession(context)"))
        val pinCommit = settings.substringAfter("val commitTvdbPin: (String) -> Unit = { value ->")
            .substringBefore("TvdbKeyFieldCard(")
        assertTrue("saving a PIN forgets the session", pinCommit.contains("TvdbApiClient.forgetSession(context)"))
    }

    // ── Status ──────────────────────────────────────────────────────────

    @Test
    fun `the verdict is remembered under the pair's digest and a replaced pair reads unchecked`() {
        assertTrue(
            "both verdicts are kept beside the credentials, in the encrypted store",
            prefs.contains("KEY_TVDB_VERIFIED_FOR = \"__tvdb_verified_for__\"") &&
                prefs.contains("KEY_TVDB_REJECTED_FOR = \"__tvdb_rejected_for__\"")
        )
        val status = prefs.substringAfter("fun tvdbVerifyStatus(").substringBefore("// ── OMDb")
        assertTrue(
            "a verdict only matches the digest it was stored for",
            status.contains("p.getString(KEY_TVDB_VERIFIED_FOR, \"\") == fingerprint") &&
                status.contains("p.getString(KEY_TVDB_REJECTED_FOR, \"\") == fingerprint")
        )
    }

    @Test
    fun `the Settings row shows Working, Rejected and Checking, and probes on save`() {
        assertTrue(
            "the probe tests the saved pair and stores its verdict by digest",
            settings.contains("TvdbApiClient.probe(creds.apiKey, creds.pin)") &&
                settings.contains("AppPreferences.markTvdbVerified(context, creds.fingerprint)") &&
                settings.contains("AppPreferences.markTvdbRejected(context, creds.fingerprint)")
        )
        assertTrue(
            "the three words the spec names",
            settings.contains("\"Checking…\"") &&
                settings.contains("\"Working — TVDB accepted this key.\"") &&
                settings.contains("\"Rejected — TVDB refused it; orders use the app's key.\"")
        )
        assertTrue(
            "a commit probes the new pair",
            settings.contains("probeTvdb()") &&
                settings.contains("val probeTvdb: () -> Unit = {")
        )
    }

    // ── The app key's own verdict (F0/F1 follow-up 2) ──────────────────

    @Test
    fun `the app key's state and words name Working, Rejected and Not configured`() {
        assertEquals(
            "a working app key says so",
            TvdbAppKeyState.WORKING,
            tvdbAppKeyState("app-key", TvdbVerifyStatus.WORKING, checking = false)
        )
        assertEquals(
            "a refused app key says so",
            TvdbAppKeyState.REJECTED,
            tvdbAppKeyState("app-key", TvdbVerifyStatus.REJECTED, checking = false)
        )
        assertEquals(
            "a blank build key is Not configured whatever a stored verdict says",
            TvdbAppKeyState.NOT_CONFIGURED,
            tvdbAppKeyState("", TvdbVerifyStatus.WORKING, checking = false)
        )
        assertEquals(
            "a probe in flight says Checking",
            TvdbAppKeyState.CHECKING,
            tvdbAppKeyState("app-key", TvdbVerifyStatus.UNCHECKED, checking = true)
        )
        assertEquals(
            "no answer yet is not a verdict",
            TvdbAppKeyState.UNCHECKED,
            tvdbAppKeyState("app-key", TvdbVerifyStatus.UNCHECKED, checking = false)
        )
        assertTrue(tvdbAppKeyLine(TvdbAppKeyState.WORKING).startsWith("App key: Working"))
        assertTrue(tvdbAppKeyLine(TvdbAppKeyState.REJECTED).startsWith("App key: Rejected"))
        assertTrue(tvdbAppKeyLine(TvdbAppKeyState.NOT_CONFIGURED).startsWith("App key: Not configured"))
    }

    @Test
    fun `the Settings row shows the app-key line, probes it lazily and never logs it`() {
        // The lazy probe moved into rememberTvdbAppKeyVerdict so the phone's
        // TVDB rows read the same cached answer (follow-up 4, 2026-12-15).
        val appKeyVerdict = source(TV_SETTINGS_APP_KEY_VERDICT)
        assertTrue(
            "the state and the words are computed at the key card's call site",
            settings.contains("val tvdbAppKey = rememberTvdbAppKeyVerdict()") &&
                appKeyVerdict.contains("return tvdbAppKeyState(pair.apiKey, tvdbAppKeyStatus, tvdbAppKeyChecking)") &&
                settings.contains("appKeyLine = tvdbAppKeyLine(tvdbAppKey),") &&
                settings.contains("appKeyWorking = tvdbAppKey == TvdbAppKeyState.WORKING")
        )
        // The TV pane is a LazyColumn that scrolls by focus: a bare line under
        // the card is not a focus stop and can sit past the bottom edge, which
        // is how 0.9.929 showed the row with no line at all. The card is the
        // focus stop, so the line is drawn inside the card's own Column, under
        // the field row.
        val card = settings.substringAfter("private fun TvdbKeyFieldCard(")
            .substringBefore("private const val AUTOPLAY_FOCUS_RETURN_ATTEMPTS")
        val fieldRowAt = card.indexOf("KBPasteChip(")
        val appKeyTextAt = card.indexOf("text = appKeyLine,")
        assertTrue(
            "the card itself draws the app-key line inside its own Column, under the field",
            fieldRowAt >= 0 && appKeyTextAt > fieldRowAt &&
                card.contains("if (appKeyLine != null) {")
        )
        assertFalse(
            "no bare app-key Text is composed outside the card",
            settings.contains("text = tvdbAppKeyLine(")
        )
        assertTrue(
            "the probe runs from an effect that re-runs per profile and verdict",
            appKeyVerdict.contains("LaunchedEffect(profileRowKey, tvdbAppKeyStatus) {") &&
                appKeyVerdict.contains("tvdbAppKeyChecking = true")
        )
        assertTrue(
            "a blank key or a remembered verdict skips the probe",
            appKeyVerdict.contains("if (pair.apiKey.isBlank() || tvdbAppKeyStatus != TvdbVerifyStatus.UNCHECKED) {") &&
                appKeyVerdict.contains("val pair = remember { TvdbCredentials(TvdbConfig.apiKey, \"\", TvdbKeyLeg.BUILTIN) }")
        )
        assertTrue(
            "the probe tests the built-in leg and stores its verdict by digest",
            appKeyVerdict.contains("when (TvdbApiClient.probe(pair.apiKey, pair.pin)) {") &&
                appKeyVerdict.contains("AppPreferences.markTvdbVerified(context, pair.fingerprint)") &&
                appKeyVerdict.contains("AppPreferences.markTvdbRejected(context, pair.fingerprint)")
        )
        assertFalse("the settings screen never logs", settings.contains("Log."))
        assertFalse("the app-key verdict helper never logs", appKeyVerdict.contains("Log."))
    }

    @Test
    fun `a login with the built-in leg records the app key's verdict`() {
        val mark = client.substringAfter("if (builtIn.apiKey.isNotBlank() && usedLeg == TvdbKeyLeg.BUILTIN) {")
            .substringBefore("val token = (outcome")
        assertTrue(
            "a token marks the app key working, under its own digest",
            mark.contains("is LoginOutcome.Token ->") &&
                mark.contains("AppPreferences.markTvdbVerified(context, builtIn.fingerprint)")
        )
        assertTrue(
            "a refusal marks it rejected",
            mark.contains("is LoginOutcome.Rejected ->") &&
                mark.contains("AppPreferences.markTvdbRejected(context, builtIn.fingerprint)")
        )
        assertTrue(
            "a transport failure proves nothing and records nothing",
            mark.contains("is LoginOutcome.Failed -> Unit")
        )
        assertFalse("no key or PIN value is printed beside the verdict", mark.contains("Log."))
    }

    @Test
    fun `a PIN with no user key still uses the app's key`() {
        assertTrue(
            "the PIN rides whichever key is in use",
            config.contains("pin.isNotBlank() -> TvdbCredentials(apiKey, pin, TvdbKeyLeg.USER)")
        )
    }

    private companion object {
        const val TVDB = "com/kennyb1201/kbstream/data/tvdb/"
        const val TVDB_API_CLIENT = "${TVDB}TvdbApiClient.kt"
        const val TVDB_CONFIG = "${TVDB}TvdbConfig.kt"
        const val TVDB_CREDENTIALS = "${TVDB}TvdbCredentials.kt"
        const val APP_PREFERENCES = "com/kennyb1201/kbstream/data/settings/AppPreferences.kt"
        const val TV_SETTINGS_SCREEN = "com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt"
        const val TV_SETTINGS_APP_KEY_VERDICT =
            "com/kennyb1201/kbstream/ui/settings/TvdbAppKeyVerdict.kt"
    }
}
