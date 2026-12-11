package com.kennyb1201.kbstream.data.backup

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * The encrypted backup file (release blocker spec 2026-12-11, F4).
 *
 * A plaintext backup is a password file: add-on URLs embed config passwords.
 * These tests pin that the default file carries none of that in the clear, that
 * the passphrase is actually required, and that an edited header or body fails
 * instead of decrypting something else.
 */
class BackupEncryptionTest {

    private val plaintext = """
        {"app":"kbstream","version":2,"scope":"profile",
         "prefs":{"addons":"[{\"manifest\":\"https://aiostreams.test/stremio/abc/password123/manifest.json\"}]"},
         "watchHistory":[{"id":"tt1:1:1","parentId":"tt1"}],"watchedStatus":[]}
    """.trimIndent()

    @Test
    fun `an encrypted export contains no payload substring`() {
        val sealed = BackupEncryption.encrypt(plaintext, "correct horse battery")
        assertTrue("the file names its own format", sealed.startsWith(BackupEncryption.MAGIC))
        assertFalse("no add-on URL", sealed.contains("aiostreams"))
        assertFalse("no config password", sealed.contains("password123"))
        assertFalse("no history ids", sealed.contains("tt1"))
        assertFalse("no app tag in the clear", sealed.contains("kbstream\",\"version"))
        assertTrue(BackupEncryption.isEncrypted(sealed))
        assertFalse("a legacy JSON backup is not encrypted", BackupEncryption.isEncrypted("{}"))
    }

    @Test
    fun `the right passphrase restores the exact document`() {
        val sealed = BackupEncryption.encrypt(plaintext, "correct horse battery")
        assertTrue(plaintext == BackupEncryption.decrypt(sealed, "correct horse battery"))
    }

    @Test
    fun `a wrong passphrase changes nothing and says so`() {
        val sealed = BackupEncryption.encrypt(plaintext, "correct horse battery")
        try {
            BackupEncryption.decrypt(sealed, "wrong")
            fail("a wrong passphrase must not open the file")
        } catch (wrong: BackupEncryption.WrongPassphrase) {
            assertTrue(wrong.message.orEmpty().contains("Nothing was changed"))
        }
    }

    @Test
    fun `an edited header or body fails to open`() {
        val sealed = BackupEncryption.encrypt(plaintext, "correct horse battery")
        val lines = sealed.trim().lines().toMutableList()

        val bodyTampered = lines.toMutableList().also {
            val body = it[2]
            it[2] = body.dropLast(2) + if (body.endsWith("AA")) "BB" else "AA"
        }.joinToString("\n")
        try {
            BackupEncryption.decrypt(bodyTampered, "correct horse battery")
            fail("an edited body must fail the tag")
        } catch (_: BackupEncryption.WrongPassphrase) {
            // Expected: the header is authenticated, the body is authenticated.
        }

        val headerTampered = lines.toMutableList().also {
            it[1] = java.util.Base64.getEncoder().encodeToString(
                String(
                    java.util.Base64.getDecoder().decode(it[1]),
                    Charsets.UTF_8
                ).replace("\"iterations\":600000", "\"iterations\":100000").toByteArray()
            )
        }.joinToString("\n")
        try {
            BackupEncryption.decrypt(headerTampered, "correct horse battery")
            fail("a weakened KDF header must fail as AAD")
        } catch (_: Exception) {
            // Named or malformed: either way nothing was imported.
        }
    }

    @Test
    fun `a file without the magic is not mistaken for an encrypted backup`() {
        try {
            BackupEncryption.decrypt("{\"app\":\"kbstream\"}", "x")
            fail("plaintext must go through the JSON importer, not this one")
        } catch (malformed: BackupEncryption.Malformed) {
            assertTrue(malformed.message.orEmpty().contains("not a KBStream backup"))
        }
    }

    @Test
    fun `the KDF cost is the documented floor`() {
        assertTrue("at least 600k PBKDF2 rounds", BackupEncryption.ITERATIONS >= 600_000)
    }
}
