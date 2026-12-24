package com.kennyb1201.kbstream.ui.settings

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Follow-up 4 (2026-12-15): the three gaps a viewer found on 0.9.929 TV.
 *
 * 1. The eye and PASTE chips beside TheTVDB key/PIN fields could not be reached
 *    by D-pad: the text field swallowed Left/Right for the caret. Every TV key
 *    field now hands Left/Right to focus, Back on a chip returns to the field,
 *    and the Clear chip is a focus stop like the others.
 * 2. A full diagnostics paste landed in the key field and saved; there was no
 *    way to clear it. Every key/PIN field on TV and phone has a Clear action
 *    and refuses absurd values (spaces/line breaks, or far longer than a key)
 *    with a message, keeping the earlier value.
 * 3. The phone had no TheTVDB rows. Both are there now, using the same
 *    profile-scoped synced setters and the same status lines as the TV rows.
 */
class KeyFieldFocusAndClearContractTest {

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

    private val field by lazy { source(TV_FIELD) }
    private val settings by lazy { source(TV_SETTINGS) }
    private val mobile by lazy { source(PHONE_SETTINGS) }
    private val prefs by lazy { source(APP_PREFERENCES) }

    // ── 1. TV D-pad reach ───────────────────────────────────────────────

    @Test
    fun `Left and Right leave a secret field for the chips beside it`() {
        assertTrue(
            "the field takes an opt-in horizontal focus exit",
            field.contains("horizontalFocusExit: Boolean = false")
        )
        assertTrue(
            "Left and Right move focus instead of moving the caret",
            field.contains("Key.DirectionLeft, Key.DirectionRight -> {") &&
                field.contains("focusManager.moveFocus(") &&
                field.contains("if (event.key == Key.DirectionRight) FocusDirection.Right")
        )
        val secret = field.substringAfter("fun KBSecretField(")
            .substringBefore("fun KBRevealChip(")
        assertTrue(
            "the masked key field opts in, so Right reaches eye, Clear and PASTE",
            secret.contains("horizontalFocusExit = true")
        )
    }

    @Test
    fun `Back on a chip returns focus to the field instead of leaving the screen`() {
        assertTrue(
            "one shared Back handler for every chip beside a field",
            field.contains("private fun backToFieldKey(backToField: FocusRequester?): Modifier =") &&
                field.contains("if (event.type == KeyEventType.KeyDown && event.key == Key.Back) {") &&
                field.contains("runCatching { backToField.requestFocus() }.isSuccess")
        )
        listOf("fun KBPasteChip(", "fun KBRevealChip(", "fun KBClearChip(").forEach { chip ->
            assertTrue("$chip takes a backToField", field.contains(chip))
        }
        assertEquals(
            "paste, eye and clear chips all use the Back handler",
            3,
            field.split("backToFieldKey(backToField)").size - 1
        )
        val secret = field.substringAfter("fun KBSecretField(")
            .substringBefore("fun KBRevealChip(")
        assertEquals(
            "the chips inside the field row are handed the field's requester",
            2,
            secret.split("backToField = focusRequester").size - 1
        )
    }

    @Test
    fun `every TV key card passes its field requester to the paste chip`() {
        assertEquals(
            "one paste chip per TV key/PIN field",
            8,
            settings.split("backToField = ").size - 1
        )
    }

    // ── 2. Clear and the absurd-value guard ─────────────────────────────

    @Test
    fun `the TV Clear chip is focusable, labelled and disappears with the value`() {
        val clear = field.substringAfter("fun KBClearChip(")
        assertTrue("drawn as a focusable chip", clear.contains("KBCard("))
        assertTrue("announced to a D-pad user", clear.contains("contentDescription = stringResource(R.string.app_clear_key)"))
        assertTrue("the glyph is a Close", clear.contains("Icons.Filled.Close"))
        assertTrue(
            "hands focus back to the field once the value is blank",
            clear.contains("runCatching { backToField?.requestFocus() }")
        )
        val secret = field.substringAfter("fun KBSecretField(")
            .substringBefore("fun KBRevealChip(")
        assertTrue(
            "the clear chip is drawn when the field holds something and a clear action is given",
            secret.contains("if (onClear != null && value.isNotEmpty()) {") &&
                secret.contains("KBClearChip(")
        )
    }

    @Test
    fun `every TV key and PIN field offers Clear and refuses an absurd value`() {
        val fields = settings.split("KBSecretField(").drop(1)
        assertEquals("eight TV key/PIN fields (seven keys, TVDB key + PIN)", 8, fields.size)
        fields.forEachIndexed { index, chunk ->
            val row = chunk.substringBefore("KBPasteChip(")
            assertTrue("field $index has no Clear action", row.contains("onClear = "))
        }
        assertTrue(
            "every TV card carries the refusal guard",
            settings.contains("apiKeyValueRejection(") && settings.contains("private fun KeyRefusalLine(")
        )
        assertTrue(
            "the refusal line is drawn in the danger tone",
            settings.contains("color = KBDangerHi,")
        )
        assertEquals(
            "each of the seven inline key cards reports its refusal",
            7,
            settings.split("KeyRefusalLine(").size - 2
        )
        val tvdbCard = settings.substringAfter("fun TvdbKeyFieldCard(")
            .substringBefore("private const val AUTOPLAY_FOCUS_RETURN_ATTEMPTS")
        assertTrue(
            "the TVDB cards take a refusal and draw it",
            tvdbCard.contains("refusal: String? = null") &&
                tvdbCard.contains("text = refusal,") &&
                tvdbCard.contains("onClear = { onCommit(\"\") }")
        )
        assertFalse("the TV settings screen never logs", settings.contains("Log."))
    }

    @Test
    fun `every phone key card offers Clear and refuses an absurd value`() {
        val card = mobile.substringAfter("private fun KeyCardMobile(")
            .substringBefore("private fun TvdbKeyCardMobile(")
        assertTrue(
            "the phone save path runs the same guard",
            card.contains("apiKeyValueRejection(value)") &&
                card.contains("refused = refusal") &&
                card.contains("value = stored")
        )
        assertTrue(
            "a CLEAR button clears through onSave, so the store and other device are updated",
            (card.contains("label = \"CLEAR\"") ||
                card.contains("R.string.addons_clear")) &&
                card.contains("onClick = { clear() }") &&
                card.contains("fun clear()") &&
                card.contains("onSave(\"\")")
        )
        assertTrue("the refusal is shown on the card", card.contains("color = KBDangerHi"))
        assertTrue(
            "the phone TVDB cards also carry a Clear button",
            mobile.substringAfter("private fun TvdbKeyCardMobile(")
                .contains("R.string.addons_clear")
        )
    }

    // ── 3. The phone TVDB rows ──────────────────────────────────────────

    @Test
    fun `the phone composes a TVDB key card and a PIN card`() {
        assertTrue(
            "both rows are in the API Keys block",
            mobile.contains("TvdbKeyCardMobile(pin = false)") &&
                mobile.contains("TvdbKeyCardMobile(pin = true)")
        )
        val card = mobile.substringAfter("private fun TvdbKeyCardMobile(")
        assertTrue(
            "the key card names TheTVDB API Key",
            card.contains("R.string.settings_thetvdb_api_key") ||
                card.contains("\"TheTVDB API Key\"")
        )
        assertTrue(
            "the PIN card names TheTVDB Subscriber PIN",
            card.contains("R.string.settings_thetvdb_subscriber_pin") ||
                card.contains("\"TheTVDB Subscriber PIN\"")
        )
        assertTrue(
            "both write through the profile-scoped synced setters",
            card.contains("AppPreferences.setTvdbApiKey(context, next)") &&
                card.contains("AppPreferences.setTvdbPin(context, next)")
        )
        assertTrue(
            "Clear writes blank through the same setters",
            card.contains("AppPreferences.setTvdbApiKey(context, \"\")") &&
                card.contains("AppPreferences.setTvdbPin(context, \"\")")
        )
        assertTrue(
            "a change drops the cached session and probes the pair, as on TV",
            card.contains("TvdbApiClient.forgetSession(context)") &&
                card.contains("TvdbApiClient.probe(creds.apiKey, creds.pin)") &&
                card.contains("AppPreferences.markTvdbVerified(context, creds.fingerprint)") &&
                card.contains("AppPreferences.markTvdbRejected(context, creds.fingerprint)")
        )
    }

    @Test
    fun `the phone TVDB rows show the same status lines as the TV rows`() {
        val card = mobile.substringAfter("private fun TvdbKeyCardMobile(")
        listOf(
            "R.string.settings_checking",
            "R.string.settings_working_tvdb_accepted_this_key",
            "R.string.settings_rejected_tvdb_refused_it_orders_use_the",
            "tvdbAppKeyLine(appKey)"
        ).forEach { line ->
            assertTrue("missing status line $line", card.contains(line))
        }
        assertTrue(
            "the app key's verdict comes from the shared helper",
            card.contains("rememberTvdbAppKeyVerdict()") &&
                settings.contains("val tvdbAppKey = rememberTvdbAppKeyVerdict()")
        )
        assertFalse("the phone settings screen never logs", mobile.contains("Log."))
    }

    @Test
    fun `a TVDB edit on the phone syncs to the TV`() {
        val synced = prefs.substringAfter("val SYNCED_API_KEYS: List<String> = listOf(")
            .substringBefore("\n    )")
        assertTrue("the TVDB key is in the synced key blob", synced.contains("KEY_TVDB_API_KEY"))
        assertTrue("the TVDB PIN is in the synced key blob", synced.contains("KEY_TVDB_PIN"))
        val keySetter = prefs.substringAfter("fun setTvdbApiKey(").substringBefore("fun getTvdbPin")
        assertTrue("a TVDB key save stamps the edit and pushes the blob now",
            keySetter.contains("stampApiKeyEdit(") && keySetter.contains("pushApiKeysBlob()"))
        val pinSetter = prefs.substringAfter("fun setTvdbPin(").substringBefore("fun markTvdbVerified")
        assertTrue("a TVDB PIN save stamps the edit and pushes the blob now",
            pinSetter.contains("stampApiKeyEdit(") && pinSetter.contains("pushApiKeysBlob()"))
    }

    private companion object {
        const val TV_FIELD = "com/kennyb1201/kbstream/ui/components/KBTextField.kt"
        const val TV_SETTINGS = "com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt"
        const val PHONE_SETTINGS = "com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt"
        const val APP_PREFERENCES = "com/kennyb1201/kbstream/data/settings/AppPreferences.kt"
    }
}
