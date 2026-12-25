package com.kennyb1201.kbstream.ui.settings

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The API-key rows are masked, and masking stays presentation-only.
 *
 * Fifth audit (2026-10-09), P1: MDBList, OpenSubtitles and TorBox each drew
 * their key in the clear on Settings -> Integrations, so anyone in the room
 * could read a live credential off the TV; the OMDb key was added later with
 * the plain field and had the same exposure. All four rows now go through
 * [com.kennyb1201.kbstream.ui.components.KBSecretField], which masks by default
 * and reveals on the eye chip.
 *
 * Read from the source, the way the other settings contracts are: this module
 * carries no Compose UI harness, so the wiring - which rows are masked, where
 * the reveal state lives, that the save/paste/status paths still see the real
 * key, and that nothing logs it - is pinned textually, while the masking
 * transformation itself is exercised in KBSecretFieldMaskingTest.
 */
class KeyFieldMaskingContractTest {

    private val settings by lazy { source(SETTINGS).squash() }
    private val field by lazy { source(FIELD).squash() }

    @Test
    fun `the four credential fields render masked`() {
        assertEquals(
            // ...Anime Skip's client id with the anime leg, the fanart.tv
            // personal key with the artwork leg, TheSportsDB's optional key
            // with the sports leg, and the shared TVDB key/PIN card (one
            // masked field for both of its rows).
            "the key rows all use the masked field",
            8,
            Regex("KBSecretField\\(").findAll(settings).count()
        )
        listOf(
            "subsKeyInput",
            "torboxKeyInput",
            "omdbKeyInput",
            "animeSkipKeyInput",
            "fanartKeyInput",
            "theSportsDbKeyInput"
        ).forEach { input ->
            assertTrue(
                "$input must go through the masked field, not a plain KBTextField",
                settings.contains("KBSecretField( value = $input,")
            )
        }
        assertTrue(
            "mdbListKeyInput must go through the masked field, not a plain KBTextField",
            settings.contains("KBSecretField(") &&
                settings.contains("value = if (mdbListBuiltIn) \"\" else mdbListKeyInput,")
        )
        assertTrue(
            "the TVDB key and PIN share the masked card, never a plain KBTextField",
            settings.contains("KBSecretField( value = input,") &&
                Regex(Regex.escape("input = tvdbKeyInput")).findAll(settings).count() == 1 &&
                Regex(Regex.escape("input = tvdbPinInput")).findAll(settings).count() == 1
        )
    }

    @Test
    fun `a key field is masked by default and drawn plain only while revealed`() {
        assertTrue(
            "dots unless the viewer asked to see it",
            field.contains(
                "if (revealed) VisualTransformation.None else PasswordVisualTransformation()"
            )
        )
        assertTrue(
            "and the field is the one thing that changes - the value is passed through",
            field.contains("visualTransformation = secretFieldTransformation(revealed)")
        )
        assertTrue(
            "so saving, pasting and verifying keep handling the real key string",
            field.contains("value = value, onValueChange = onValueChange,") &&
                field.contains("onFocusChanged = { focused -> fieldFocused = focused")
        )
    }

    @Test
    fun `the reveal does not persist across a screen re-entry`() {
        assertTrue(
            "it starts masked every time the composable is entered (keyed on " +
                "revealable, so a field that must stay masked can never inherit a reveal)",
            field.contains("var revealed by remember(revealable) { mutableStateOf(false) }")
        )
        assertFalse(
            "rememberSaveable would restore a revealed key after a rotation/re-entry",
            field.contains("by rememberSaveable")
        )
        assertTrue(
            "and it re-masks when focus leaves both the field and the chip",
            field.contains("if (shouldRemaskKey(fieldFocused, chipFocused)) revealed = false")
        )
        assertFalse(
            "the revealed flag is UI state and must never be written to prefs",
            settings.contains("setKeyRevealed") || field.contains("AppPreferences")
        )
    }

    @Test
    fun `the eye chip is focusable and its state is announced`() {
        assertTrue(
            "a D-pad user has to be able to reach it",
            field.contains("KBCard( onClick = onToggle,")
        )
        assertTrue(
            "and the D-pad user cannot see the glyph change, so the label reports the state",
            field.contains("if (revealed) \"Hide API key\" else \"Show API key\"")
        )
        assertFalse(
            "an unlabelled eye is not announced at all",
            field.contains("contentDescription = \"Toggle\"")
        )
    }

    @Test
    fun `paste, Done and blur still save the real key`() {
        // Unchanged by the masking work: three save paths per row, because a
        // remote user routinely navigates away instead of pressing Done.
        assertEquals(
            "the OpenSubtitles key keeps its three paths",
            3,
            Regex(Regex.escape("AppPreferences.setOpensubtitlesApiKey(context, subsKeyInput)"))
                .findAll(settings)
                .count()
        )
        // MDBList saves through ONE commit path now, like TorBox: the write has
        // to re-open the ratings leg and drain it, so it lives in
        // MdbListClient.saveApiKey rather than being repeated three times here
        // (spec audit 2026-11-18, Data M1).
        assertEquals(
            "paste, Done and blur all still commit, through that one path",
            3,
            Regex(Regex.escape("MdbListClient.saveApiKey(context, mdbListKeyInput)"))
                .findAll(settings)
                .count()
        )
        assertFalse(
            "and none of them writes the preference behind the leg's back",
            settings.contains("AppPreferences.setMdbListApiKey(context, mdbListKeyInput)")
        )
        // TorBox now saves through ONE commit path instead of three identical
        // calls (it has to arm the library round when the key changes), so the
        // three routes are pinned on that path and the write on its body.
        assertEquals(
            "paste still commits",
            1,
            Regex(Regex.escape("commitTorboxKey(pasted)")).findAll(settings).count()
        )
        assertEquals(
            "Done and blur still commit",
            2,
            Regex(Regex.escape("commitTorboxKey(torboxKeyInput)"))
                .findAll(settings)
                .count()
        )
        assertEquals(
            "and the one path writes the real key, once",
            1,
            Regex(Regex.escape("AppPreferences.setTorboxApiKey(context, key)"))
                .findAll(settings)
                .count()
        )
        assertTrue(
            "and the status line still reads off the real key's saved state",
            settings.contains("if (mdbListKeySaved)") &&
                settings.contains("R.string.settings_mdblist_connected") &&
                settings.contains("if (subsKeySaved)") &&
                settings.contains("if (torboxKeySaved)")
        )
    }

    @Test
    fun `a saved key reads as saved before anything is retyped`() {
        // Reported 2026-10-22: a kids profile said "MDBList — Not connected" and
        // "doesn't show the TorBox key or say if it's connected" over keys the
        // device still held. Every one of these flags used to start `false` and
        // only flip when the pane itself saved something in that session, so a
        // revisit - on any profile - reported a saved key as absent.
        listOf(
            "mdbListKeySaved" to "AppPreferences.hasPastedMdbListApiKey(context)",
            "subsKeySaved" to "AppPreferences.getOpensubtitlesApiKey(context).isNotBlank()",
            "torboxKeySaved" to "AppPreferences.getTorboxApiKey(context).isNotBlank()",
            "omdbKeySaved" to "AppPreferences.getOmdbApiKey(context).isNotBlank()"
        ).forEach { (flag, seed) ->
            assertFalse(
                "$flag must not start false: a stored key has to read as stored",
                settings.contains("var $flag by remember { mutableStateOf(false) }")
            )
            assertFalse(
                "nor start false behind the profile key",
                settings.contains(
                    "var $flag by remember(profileRowKey) { mutableStateOf(false) }"
                )
            )
            assertTrue(
                "$flag must be seeded from the store the app actually reads, " +
                    "and re-seeded on a profile switch: the store behind it is per " +
                    "profile, so a saved key from the profile just left must not " +
                    "keep reading as saved here",
                settings.contains(
                    "var $flag by remember(profileRowKey) { mutableStateOf($seed) }"
                )
            )
        }
    }

    @Test
    fun `a kids profile can enter a key but never reveal one`() {
        // m11 as amended: the field stays composed (a profile holding no key had
        // no way to paste one, and the card's click raised a focus requester
        // attached to nothing), while the eye chip - the only press that would
        // unmask a stored value - is suppressed for the same profiles.
        assertEquals(
            "every secret field keeps the kids rule, the two TVDB ones included",
            9,
            Regex("revealable = !kidsKeysHidden").findAll(settings).count()
        )
        assertFalse(
            "and none is left out of composition again",
            settings.contains("if (!kidsKeysHidden) KBSecretField(")
        )
        assertTrue(
            "the paste chip is reachable there too - entering a key is the point",
            !settings.contains("if (!kidsKeysHidden) KBPasteChip(")
        )
    }

    @Test
    fun `no key material can reach a log`() {
        listOf(settings to "SettingsScreen.kt", field to "KBTextField.kt").forEach { (src, name) ->
            assertFalse("$name must not log", src.contains("Log."))
            assertFalse("$name must not print", src.contains("println("))
            assertFalse("$name must not print", src.contains("System.out"))
            assertFalse("$name must not print", src.contains("printStackTrace"))
        }
    }

    private fun String.squash(): String =
        replace(Regex("\\s+"), " ").trim()

    private fun source(path: String): String {
        val file = File(findMainSourceRoot(), path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findMainSourceRoot(): File {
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

    private companion object {
        const val SETTINGS = "com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt"
        const val FIELD = "com/kennyb1201/kbstream/ui/components/KBTextField.kt"
    }
}
