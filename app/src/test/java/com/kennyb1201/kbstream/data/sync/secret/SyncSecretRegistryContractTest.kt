package com.kennyb1201.kbstream.data.sync.secret

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The F1 registry is only a gate if a new pref key cannot slip past it
 * (release blocker spec 2026-12-11).
 *
 * The classification lives in [SyncSecretRegistry]; this test reads the one
 * file that declares pref keys and fails when a key is in neither list. That is
 * the same shape as the `*SECRET*` BuildConfig pin: the rule is enforced by the
 * build, not by somebody remembering to ask.
 */
class SyncSecretRegistryContractTest {

    private fun readSource(path: String): String {
        val file = File(findSourceRoot(), path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    /** A repo-relative file found by walking up, the way [findSourceRoot] does. */
    private fun readRepoFile(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate.readText()
            val prefixed = File(dir, "app/$relative")
            if (prefixed.isFile) return prefixed.readText()
            dir = dir.parentFile
        }
        throw AssertionError("repo file not found walking up: $relative")
    }

    private val source: String by lazy {
        readSource("com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt")
    }

    /** Every `const val KEY_X = "value"` the payload declares, with its value. */
    private fun declaredKeys(): Map<String, String> {
        val pattern = Regex("""const val (KEY_[A-Z_]+) = "([^"]*)"""")
        return pattern.findAll(source).associate { match ->
            match.groupValues[1] to match.groupValues[2]
        }
    }

    @Test
    fun `every pref key is classified as secret or plain`() {
        val declared = declaredKeys()
        assertTrue("no KEY_ constants found - the scan itself broke", declared.size >= 20)

        val unclassified = declared
            .filterValues { value -> value !in SyncSecretRegistry.allKeys }
            .keys
        assertEquals(
            "pref keys with no F1 classification: $unclassified",
            emptySet<String>(),
            unclassified
        )
    }

    @Test
    fun `the registry names no key the payload does not declare`() {
        val values = declaredKeys().values
        val stale = SyncSecretRegistry.allKeys.filter { it !in values }
        assertEquals("registry keys that no longer exist: $stale", emptyList<String>(), stale)
    }

    @Test
    fun `a secret key is secret in both stored shapes`() {
        // The writer holds "trakt_auth"; the reader holds "p:<profileId>:trakt_auth".
        // Both must classify the same, or one side of the sync would skip the seal.
        assertTrue(SyncSecretRegistry.isSecret("trakt_auth"))
        assertTrue(SyncSecretRegistry.isSecret("p:abc123:trakt_auth"))
        assertFalse(SyncSecretRegistry.isSecret("p:abc123:library"))
        assertFalse(SyncSecretRegistry.isSecret("display_prefs"))
    }

    @Test
    fun `the credential keys are all secret and the viewer state is not`() {
        // The seven that must never be readable server-side. Named one by one so
        // a silent re-classification cannot pass as a green build.
        listOf(
            "simkl_auth",
            "trakt_auth",
            "bingecat_auth",
            "kitsu_auth",
            "mal_auth",
            "anilist_auth",
            "api_keys",
            "iptv_config",
            "addons",
            "profiles"
        ).forEach { key ->
            assertTrue("$key must be SECRET", SyncSecretRegistry.isSecret(key))
        }
        listOf("display_prefs", "library", "kb_home_order", "dismissals").forEach { key ->
            assertFalse("$key must stay PLAIN", SyncSecretRegistry.isSecret(key))
        }
    }

    @Test
    fun `the outbox seals at the one place rows enter it`() {
        val sync = readSource("com/kennyb1201/kbstream/data/sync/SupabaseSync.kt")
        val enqueue = sync.substringAfter("fun enqueuePrefs(")
            .substringBefore("\n    }\n")
        assertTrue(
            "enqueuePrefs must ask the key ring before queueing a SECRET row",
            enqueue.contains("SyncSecretBlobs") &&
                enqueue.contains("canPublishSecret()")
        )
        assertTrue(
            "a locked ring must publish nothing at all",
            enqueue.contains("SECRET row not published")
        )
        assertTrue(
            "the outbox keeps this device's own plaintext, sealed at flush",
            enqueue.contains("OutboxItem(TABLE_PREFS, \"pref_key\", stored, payload)")
        )

        // The wire is where the seal must be impossible to skip.
        val flush = sync.substringAfter("private suspend fun flushOutbox(")
            .substringBefore("private suspend fun pushPrefsBlobs(")
        assertTrue(
            "flushOutbox must seal SECRET pref rows before upload",
            flush.contains("SyncSecretBlobs") && flush.contains("sealForPublish")
        )
        assertTrue(
            "an unsealable row must be held back, not sent in the clear",
            flush.contains("?: return@row")
        )
    }

    @Test
    fun `the applier opens a blob before anything reads it`() {
        val applier = source.substringAfter("suspend fun applyForProfile(")
        val head = applier.substringBefore("val encoded =")
        assertTrue(
            "applyForProfile must open the envelope first",
            head.contains("SyncSecretBlobs") && head.contains("openForApply")
        )
        assertTrue(
            "an unreadable row must be skipped, not applied",
            head.contains(") ?: return")
        )
    }

    @Test
    fun `sign-in unlocks the ring before the pull and sign-out wipes it`() {
        val sync = readSource("com/kennyb1201/kbstream/data/sync/SupabaseSync.kt")
        val signIn = sync.substringAfter("fun signIn(context: Context, email: String, password: String)")
            .substringBefore("fun signUp(")
        val unlock = signIn.indexOf("unlockSecretKeyRing(context, password)")
        val pull = signIn.indexOf("pullAllNow(context)")
        assertTrue("sign-in must unlock the data key", unlock >= 0)
        assertTrue("the ring must be unlocked BEFORE the pull", unlock < pull)

        val signOut = sync.substringAfter("fun signOut(context: Context)")
        assertTrue(
            "sign-out must wipe the data key",
            signOut.contains("SyncKeyRing.wipe(context)")
        )
    }

    @Test
    fun `the key ring row has its own table and the SQL creates it owner-only`() {
        val sql = readRepoFile("docs/supabase_sync_rls.sql")
        assertTrue(sql.contains("create table if not exists public.sync_keys"))
        assertTrue(
            "sync_keys needs the owner policy",
            sql.contains("create policy \"kbstream_own_keys\"")
        )
        assertTrue(
            "sync_keys must be in the ownership pass",
            sql.contains("'sync_keys'")
        )
    }
}
