package com.kennyb1201.kbstream.ui.settings

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The one rule behind every Settings row's `remember` key (spec 2026-11-30,
 * "bare-remember device-local rows"; see [ProfileRowKey] for the prose version).
 *
 * A row that mirrors a preference is seeded once, and must re-seed on the axis
 * that preference actually travels:
 *
 *  - a key in `PrefsPayloadBuilder.SYNCED_PREF_KEYS` travels between devices, so
 *    the row keys on `syncedRevision` - a blob pulled from another box re-seeds
 *    it where it stands;
 *  - every other key is device-local: excluded from the sync payload, so another
 *    box's answer must never move it. But the store behind it is the ACTIVE
 *    PROFILE's (`ProfileStorage.prefsName`), so the row keys on
 *    `profileRowKey` - a profile switch re-seeds it exactly once, and a push
 *    from another device still cannot.
 *
 * A bare `remember { }` over a per-profile getter is the shape that left the
 * hold-to-glide, screensaver, software-bitmap, dynamic-colour, last-pane and
 * Fanart-key rows showing the profile that had just been left. This test is the
 * pin the rule never had: it walks both Settings files, resolves each seed's
 * getters back to their preference keys through AppPreferences' own source, and
 * fails with the row's name and line in the message.
 *
 * Source-reading, like the other Settings contracts: the rows are Compose state
 * seeded inside an 8k-line screen, and the point here is the SEED, not a
 * recomposition a test harness could stage.
 */
class SettingsRowKeyRuleContractTest {

    private val tv by lazy { readSource(TV) }
    private val phone by lazy { readSource(PHONE) }
    private val appPreferences by lazy { readSource(APP_PREFERENCES) }
    private val syncPayload by lazy { readSource(SYNC_PAYLOAD) }

    // ── F3.1: the rule, as a test ──────────────────────────────────────────

    @Test
    fun `every seed over a preference keys on the axis that preference travels`() {
        val prefKeyOf = prefKeyByGetter()
        val synced = syncedPrefKeys()
        val seeds = seeds(TV_FILE, tv) + seeds(PHONE_FILE, phone)
        assertTrue("the sweep found no remembered preference rows at all", seeds.size > 20)

        val problems = mutableListOf<String>()
        val exempted = mutableSetOf<String>()
        seeds.forEach { seed ->
            val prefKeys = seed.getters.map { getter ->
                prefKeyOf[getter]
                    ?: error(
                        "${seed.file}:${seed.line}: cannot resolve $getter to a " +
                            "preference key through AppPreferences - extend this test's " +
                            "parse rather than skipping it"
                    )
            }
            val exemption = exemptionFor(seed)
            if (exemption != null) {
                exempted += "$exemption:${seed.file}:${seed.name}"
                return@forEach
            }
            val expected = when {
                prefKeys.any { it in synced } -> "syncedRevision"
                else -> "profileRowKey"
            }
            if (seed.key != expected) {
                problems += "${seed.file}:${seed.line}: `${seed.name}` reads " +
                    "${prefKeys.joinToString()} and must be seeded on $expected, " +
                    "not ${if (seed.key.isBlank()) "a bare remember" else seed.key}"
            }
        }
        assertTrue(
            "Settings rows seeded on the wrong axis (a bare remember over a " +
                "per-profile getter shows the profile that was just left):\n" +
                problems.joinToString("\n"),
            problems.isEmpty()
        )
        assertEquals(
            "the exemption list must name exactly the deliberate exceptions - a " +
                "new one is a decision, not an accident. Found: $exempted",
            EXEMPTIONS.size,
            exempted.size
        )
    }

    // ── F3.2: the rows this spec fixed, by name ───────────────────────────

    @Test
    fun `the rows this fix keyed are keyed, and each failure names its row`() {
        // Name the rows rather than count them: a future bare-remember
        // reintroduction has to fail naming the row that regressed.
        val expected = listOf(
            "hold-to-glide" to (TV_FILE to "holdToGlide"),
            "screensaver switch" to (TV_FILE to "screensaverEnabled"),
            "screensaver wait" to (TV_FILE to "screensaverTimeoutMinutes"),
            "last-read pane" to (TV_FILE to "selectedPane"),
            "Fanart client key" to (TV_FILE to "fanartKeyInput"),
            "software image bitmaps (TV)" to (TV_FILE to "softwareImageBitmaps"),
            "software image bitmaps (phone)" to (PHONE_FILE to "softwareImageBitmaps")
        )
        val seeds = seeds(TV_FILE, tv) + seeds(PHONE_FILE, phone)
        expected.forEach { (row, where) ->
            val (file, name) = where
            val seed = seeds.lastOrNull { it.file == file && it.name == name }
            assertTrue("$row: no `$name` seed found in $file", seed != null)
            assertEquals(
                "$row must be seeded on the profile: the store behind it is the " +
                    "active profile's, so a switch that leaves it bare shows the " +
                    "previous profile's value ($file:${seed!!.line})",
                "profileRowKey",
                seed.key
            )
        }
    }

    // ── the deliberate exceptions, each with its reason ───────────────────

    /**
     * Seeds the rule must let through, keyed by file and row name.
     *
     * Both are reads, not row mirrors:
     *
     *  - `torboxResyncReady` is a derived readiness boolean - "is TorBox library
     *    sync on AND a key stored" - so it belongs to the sync axis (its toggle
     *    is synced); the API key it also reads is blob-synced and is only
     *    consulted to answer "is there a key at all".
     *  - `seed` is the custom-accent mix's starting colour. The screen's own
     *    comment calls the mixing bars an edit in progress, seeded once so a
     *    live change cannot yank the sliders; a profile switch mid-mix drops the
     *    half-built colour, which is the same rule as unsaved typed key text.
     *  - `dynamicColor` is device-local on purpose (F4): it reads the device
     *    store, so it stays seeded once per device, not per profile.
     */
    private fun exemptionFor(seed: Seed): String? = EXEMPTIONS[seed.file to seed.name]

    // ── source parsing ─────────────────────────────────────────────────────

    private data class Seed(
        val file: String,
        val line: Int,
        val name: String,
        val key: String,
        val getters: List<String>
    )

    /** AppPreferences' `getX(context)` → the pref key its body reads. */
    private fun prefKeyByGetter(): Map<String, String> {
        val constants = Regex("const val (KEY_[A-Z0-9_]+)\\s*=\\s*\"([^\"]+)\"")
            .findAll(appPreferences)
            .associate { it.groupValues[1] to it.groupValues[2] }
        val map = mutableMapOf<String, String>()
        // Block-bodied and expression-bodied getters alike: the body is read
        // from the signature to the next member.
        Regex("fun (get\\w+)\\(context: Context[^)]*\\)")
            .findAll(appPreferences)
            .forEach { match ->
                val rest = appPreferences.substring(match.range.last + 1)
                val end = Regex("\\n {4}\\S").find(rest)?.range?.first ?: rest.length
                val body = rest.substring(0, end)
                Regex("\\b(KEY_[A-Z0-9_]+)\\b")
                    .findAll(body)
                    .mapNotNull { constants[it.groupValues[1]] }
                    .firstOrNull()
                    ?.let { map[match.groupValues[1]] = it }
            }
        return map
    }

    /** The keys that actually leave the device (the allowlist, not the docs). */
    private fun syncedPrefKeys(): Set<String> {
        val block = syncPayload
            .substringAfter("SYNCED_PREF_KEYS = setOf(")
            .substringBefore("\n    )")
        return Regex("\"([^\"]+)\"").findAll(block).map { it.groupValues[1] }.toSet()
    }

    /** Every `val/var NAME by|= remember(key) { ... }` whose body reads a pref. */
    private fun seeds(file: String, source: String): List<Seed> =
        Regex("(?:var|val)\\s+(\\w+)\\s+(?:by|=)\\s*remember\\s*(\\([^)]*\\))?\\s*\\{")
            .findAll(source)
            .mapNotNull { match ->
                val body = blockAt(source, match.range.last)
                val getters = Regex("AppPreferences\\.(get\\w+)")
                    .findAll(body)
                    .map { it.groupValues[1] }
                    .toList()
                if (getters.isEmpty()) return@mapNotNull null
                Seed(
                    file = file,
                    line = source.substring(0, match.range.first).count { it == '\n' } + 1,
                    name = match.groupValues[1],
                    key = match.groupValues[2].trim().removePrefix("(").removeSuffix(")"),
                    getters = getters
                )
            }
            .toList()

    /** The text from the `{` at [open] to its matching `}`. */
    private fun blockAt(source: String, open: Int): String {
        var depth = 0
        var i = open
        while (i < source.length) {
            when (source[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return source.substring(open, i + 1)
                }
            }
            i++
        }
        return source.substring(open)
    }

    private fun readSource(path: String): String {
        val file = File(findSourceRoot(), path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in prefixes) {
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private companion object {
        const val UI = "com/kennyb1201/kbstream/ui"
        const val TV_FILE = "SettingsScreen.kt"
        const val PHONE_FILE = "SettingsScreenMobile.kt"
        const val TV = "$UI/settings/$TV_FILE"
        const val PHONE = "$UI/mobile/$PHONE_FILE"
        const val APP_PREFERENCES =
            "com/kennyb1201/kbstream/data/settings/AppPreferences.kt"
        const val SYNC_PAYLOAD =
            "com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt"

        /** Deliberate exceptions - see [exemptionFor]'s doc. */
        val EXEMPTIONS = mapOf(
            (TV_FILE to "torboxResyncReady") to "derived readiness, on the sync axis",
            (PHONE_FILE to "torboxResyncReady") to "derived readiness, on the sync axis",
            (TV_FILE to "seed") to "accent mix in progress, seeded once on purpose",
            (PHONE_FILE to "dynamicColor") to "device-local (F4), seeded once per device"
        )
    }
}
