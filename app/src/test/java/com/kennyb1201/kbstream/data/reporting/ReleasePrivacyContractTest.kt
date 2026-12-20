package com.kennyb1201.kbstream.data.reporting

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F5 (Sentry scrubbing + opt-out) and F9 (visible, bounded token-store
 * fallback) of the release blocker spec, 2026-12-11.
 *
 * The scrubbing half is a behaviour test - [Redaction.hostOnly] is pure. The
 * rest are source pins: the toggles, the release gate and the session-only
 * fallback need an Application, a keystore and a viewer, none of which a unit
 * test has. What a pin can do is fail the build when a refactor quietly removes
 * the gate that makes the promise true.
 */
class ReleasePrivacyContractTest {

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

    private val app = source("app/src/main/java/com/kennyb1201/kbstream/MainApplication.kt")
    private val store = source("app/src/main/java/com/kennyb1201/kbstream/data/security/SecureTokenStore.kt")
    private val tv = source("app/src/main/java/com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt")
    private val phone = source("app/src/main/java/com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt")
    private val diagnostics = source("app/src/main/java/com/kennyb1201/kbstream/data/reporting/Diagnostics.kt")

    // ── F5: transactions are scrubbed ───────────────────────────────

    @Test
    fun performanceEventsAreScrubbedToTheHost() {
        val start = app.indexOf("options.beforeSendTransaction")
        assertTrue("beforeSendTransaction is gone", start > 0)
        val end = app.indexOf("options.beforeBreadcrumb", start)
        assertTrue("the transaction scrub cannot be delimited", end > start)
        val body = app.substring(start, end)
        // The protocol objects are read-only in this callback, so the rule is a
        // DROP, not a rewrite: anything that hostOnly would shorten costs the
        // whole event.
        assertTrue(
            "the transaction name must be read for judging",
            body.contains("runCatching { transaction.transaction }")
        )
        assertTrue("the name is judged by the same rule", body.contains("Redaction.isHostOnlySafe(name)"))
        assertTrue("span descriptions are judged", body.contains("Redaction.isHostOnlySafe(span.description)"))
        assertTrue("span data values are judged", body.contains("Redaction.isHostOnlySafe(value)"))
        assertTrue("an unsafe event is dropped", body.contains("if (unsafe) null else transaction"))
    }

    @Test
    fun hostOnlyKeepsTheServiceAndDropsEverythingBelowIt() {
        assertEquals(
            "https://addon.example",
            Redaction.hostOnly("https://addon.example/manifest.json?username=kenny&password=hunter2")
        )
        assertEquals(
            "http://192.168.1.10",
            Redaction.hostOnly("http://192.168.1.10:8080/live/kenny/hunter2/12345.ts")
        )
        // A bare bearer token is a value [text] already knows; hostOnly must not
        // resurrect it by returning the input untouched.
        assertTrue(
            Redaction.hostOnly("Bearer abc123").let { !it.contains("abc123") }
        )
        assertEquals("", Redaction.hostOnly(null))
    }

    // ── F5: the opt-out is real ─────────────────────────────────────

    @Test
    fun aHostOnlyValueIsTheSafeShapeAndAPathIsNot() {
        assertTrue(Redaction.isHostOnlySafe("https://addon.example"))
        assertTrue(Redaction.isHostOnlySafe("GET /streams"))
        assertTrue(Redaction.isHostOnlySafe(null))
        assertTrue(!Redaction.isHostOnlySafe("https://addon.example/manifest.json?password=x"))
        assertTrue(!Redaction.isHostOnlySafe("http://192.168.1.10:8080/live/a/b/1.ts"))
    }

    @Test
    fun theOptOutStopsInitialisationRatherThanFilteringAfterwards() {
        val start = app.indexOf("private fun initCrashReporting()")
        assertTrue("initCrashReporting is gone", start > 0)
        val call = app.indexOf("SentryAndroid.init(this)", start)
        val gate = app.indexOf("CrashReportPrefs.enabled(this)", start)
        assertTrue("the viewer's switch is not consulted", gate > 0)
        assertTrue("the switch must be read BEFORE Sentry is initialised", gate < call)
        assertTrue(
            "off must return before init",
            app.substring(start, call).contains("return")
        )
        val reporter = source("app/src/main/java/com/kennyb1201/kbstream/data/reporting/CrashReporter.kt")
        assertTrue(
            "the gate composes with the DSN/unit-test check",
            reporter.contains("internal fun shouldInitCrashReporting(dsn: String, userEnabled: Boolean)") &&
                reporter.contains("userEnabled && shouldInitCrashReporting(dsn)")
        )
        assertTrue(
            "default must be on",
            source("app/src/main/java/com/kennyb1201/kbstream/data/reporting/CrashReportPrefs.kt")
                .contains("getBoolean(KEY_ENABLED, true)")
        )
    }

    @Test
    fun bothSurfacesOfferTheSwitch() {
        listOf("TV" to tv, "phone" to phone).forEach { (name, text) ->
            assertTrue(
                "$name: the toggle is gone",
                text.contains("SEND CRASH REPORTS: ON") ||
                    text.contains("R.string.settings_send_crash_reports_on")
            )
            assertTrue("$name: it writes the pref", text.contains("CrashReportPrefs.setEnabled("))
        }
    }

    // ── F9: the fallback is visible and bounded ─────────────────────

    /**
     * REWRITTEN 2026-12-12 for the field report from a TCL box on Android 12.
     *
     * This case used to demand that a release build never writes a credential
     * in the clear (`allowPlaintextFallback = false`) and that a keystore which
     * had worked once must never downgrade. On that device the Tink keyset could
     * not be built at all, so every store went session-only and every restart
     * signed the viewer out, with the integrations disconnected. The rule was the
     * bug. What is pinned now is the shape that keeps a session AND says why:
     * persist to the app-private plain file, retry encryption every launch, adopt
     * the file once a keyset exists, and report the exception class.
     */
    @Test
    fun aBrokenKeystoreStillKeepsTheSession() {
        val start = store.indexOf("private fun open(")
        assertTrue("open() is gone", start > 0)
        val end = store.indexOf("private fun reportFallback(", start)
        val body = store.substring(start, end)
        assertTrue(
            "a broken keystore must persist the session to the plain file",
            body.contains("modes[name] = StoreMode.PLAIN") &&
                body.contains("reportFallback(name, \"plain\")")
        )
        assertTrue(
            "the old downgrade gate is gone",
            !body.contains("everWorked ||")
        )
        assertTrue(
            "the fallback is still the switch a caller can refuse",
            body.contains("if (!allowPlaintextFallback)") &&
                body.contains("return SessionOnlyPrefs()")
        )
        assertTrue(
            "the plain file is adopted back once a keyset exists",
            body.contains("recoverPlaintextStore(context, name, encryptedStore)")
        )
        assertTrue(
            "the reason is the exception class, not the word fallback",
            store.contains("fault.javaClass.simpleName + if (words.isNullOrEmpty())") &&
                store.contains("\"token store fallback: \${keyFailureWord()}\"")
        )
    }

    /**
     * The 2026-12-12 field report named `IllegalArgumentException` on two
     * devices. Tink's `withSharedPref` takes a preferences FILE name as its third
     * argument; the code passed the master key URI there and never called
     * `withMasterKeyUri` at all, so no keyset could ever be built. This pins the
     * three arguments apart, because reading them as one is what cost a release.
     */
    @Test
    fun theKeysetNamesItsFileAndItsMasterKeySeparately() {
        assertTrue(
            "withSharedPref must take a preferences file name, not the key URI",
            store.contains(".withSharedPref(context, KEYSET_NAME, KEYSET_PREFS)") &&
                !store.contains(".withSharedPref(context, KEYSET_NAME, MASTER_KEY_URI)")
        )
        assertTrue(
            "the master key URI goes to withMasterKeyUri",
            store.contains(".withMasterKeyUri(MASTER_KEY_URI)")
        )
        assertTrue(
            "the two names are distinct constants",
            store.contains("private const val KEYSET_NAME = \"kbstream_secure_keyset\"") &&
                store.contains(
                    "private const val KEYSET_PREFS = \"kbstream_secure_keyset_prefs\""
                )
        )
    }

    @Test
    fun aBrokenKeysetIsRetriedAndNamedInThePaste() {
        assertTrue(
            "one retry before the fault is reported",
            store.contains("runCatching { buildAead(context) }.getOrElse { second ->")
        )
        assertTrue(
            "diagnostics name the failure class beside the count",
            store.contains("val why = keyFailure ?: return count") &&
                store.contains("return \"\$count/\$why\"")
        )
    }

    @Test
    fun aReleaseBuildDoesNotSwitchTheFallbackOff() {
        assertTrue(
            "the release gate is back",
            !app.contains("allowPlaintextFallback = false")
        )
    }

    @Test
    fun theFallbackIsVisibleInSettingsAndInThePaste() {
        assertTrue("healthWord is gone", store.contains("fun healthWord(): String"))
        assertTrue("isFallingBack is gone", store.contains("fun isFallingBack(): Boolean"))
        assertTrue(
            "the diagnostics paste must say which mode",
            diagnostics.contains("\"tokenStore=\" +")
        )
        listOf("TV" to tv, "phone" to phone).forEach { (name, text) ->
            assertTrue(
                "$name: the warning is gone",
                text.contains("couldn't build the token key") ||
                    text.contains("R.string.settings_this_device_couldnt_build_the_token_key")
            )
            assertTrue("$name: the health row is gone", text.contains("SecureTokenStore.healthWord()"))
        }
    }

    @Test
    fun aPlainFallbackIsRecoveredIntoTheEncryptedStore() {
        assertTrue(
            "the plain->secure migration is gone",
            store.contains("private fun recoverPlaintextStore(")
        )
        assertTrue(
            "it must delete the plaintext file once copied",
            store.contains("runCatching { file.delete() }")
        )
        assertTrue(
            "it runs only when encryption is available again",
            store.indexOf("recoverPlaintextStore(context, name, encryptedStore)") in
                store.indexOf("if (encryptedStore != null)")..store.indexOf(
                    "if (!allowPlaintextFallback)"
                )
        )
    }
}
