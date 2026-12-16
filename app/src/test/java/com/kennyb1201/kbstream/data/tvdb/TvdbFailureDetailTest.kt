package com.kennyb1201.kbstream.data.tvdb

import com.kennyb1201.kbstream.data.settings.MAX_API_KEY_LENGTH
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The TVDB login failure detail and request-shape audit (spec 2026-12-16).
 *
 * The field build showed `other:IllegalArgumentException` with no frame or
 * message. These pins make the next paste name the app frame and a sanitized
 * message, and keep credentials, whitespace and control characters out of every
 * request value before OkHttp sees them.
 */
class TvdbFailureDetailTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("not found walking up: $relative")
    }

    private val client by lazy {
        repoFile("app/src/main/java/com/kennyb1201/kbstream/data/tvdb/TvdbApiClient.kt")
            .readText()
    }
    private val config by lazy {
        repoFile("app/src/main/java/com/kennyb1201/kbstream/data/tvdb/TvdbConfig.kt").readText()
    }
    private val prefs by lazy {
        repoFile("app/src/main/java/com/kennyb1201/kbstream/data/settings/AppPreferences.kt")
            .readText()
    }
    private val proguard by lazy { repoFile("app/proguard-rules.pro").readText() }

    @Test
    fun `the top app frame is named without synthetic coroutine frames`() {
        val error = IllegalArgumentException("bad value").apply {
            stackTrace = arrayOf(
                StackTraceElement("okhttp3.Headers\$Builder", "checkValue", "Headers.kt", 10),
                StackTraceElement(
                    "com.kennyb1201.kbstream.data.tvdb.TvdbApiClient\$requestLogin\$2",
                    "invokeSuspend",
                    "TvdbApiClient.kt",
                    20
                ),
                StackTraceElement(
                    "com.kennyb1201.kbstream.data.tvdb.TvdbApiClient",
                    "requestLogin",
                    "TvdbApiClient.kt",
                    30
                ),
                StackTraceElement("okhttp3.RealCall", "execute", "RealCall.kt", 40)
            )
        }
        assertEquals("TvdbApiClient.requestLogin", tvdbThrowingFrame(error))
    }

    @Test
    fun `the sanitized message strips every secret and credential-looking value`() {
        val key = "c9c21c36-2fc3-4e7f-827b-9a3173ad73d0"
        val pin = "4821"
        val jwt = "eyJhbGciOiJIUzI1NiJ9.eyJleHAiOjF9.signature"
        val message =
            "Header \"$key\" pin=$pin " +
                "https://user:pass@api4.thetvdb.com/v4/login?apikey=$key " +
                "Bearer $jwt <html>body</html>"
        val clean = tvdbSanitizedFailureMessage(
            IllegalArgumentException(message),
            listOf(key, pin, jwt)
        )
        assertFalse("no key", clean.contains(key))
        assertFalse("no PIN", clean.contains(pin))
        assertFalse("no token", clean.contains(jwt))
        assertFalse("no URL userinfo", clean.contains("user:pass"))
        assertFalse("no URL query", clean.contains("apikey"))
        assertFalse("no response body", clean.contains("body"))
        assertTrue("public host stays", clean.contains("api4.thetvdb.com"))
        assertFalse("sanitized message stays bounded", clean.length > 161)

        val shape = tvdbSanitizedFailureMessage(
            IllegalArgumentException("value $key rejected"),
            listOf(key)
        )
        assertEquals("value [redacted:len=36:class=ascii] rejected", shape)
    }

    @Test
    fun `request credentials strip outer whitespace and refuse interior control characters`() {
        assertEquals("key123", tvdbRequestCredential("  key123\n"))
        assertEquals("", tvdbRequestCredential("   "))
        assertNull(tvdbRequestCredential("two words"))
        assertNull(tvdbRequestCredential("abc\u0000def"))
        assertNull(tvdbRequestCredential("abc\ndef"))
        assertNull(tvdbRequestCredential("x".repeat(MAX_API_KEY_LENGTH + 1)))
        assertNotNull(tvdbRequestCredential("x".repeat(MAX_API_KEY_LENGTH)))
    }

    @Test
    fun `headers and bearer tokens accept only safe shapes`() {
        assertEquals("KBStream/0.9.942", tvdbHeaderSafe("KBStream/0.9.942", "KBStream"))
        assertEquals("KBStream/0.9.942", tvdbHeaderSafe("KBStream/0.9.942\r\n", "KBStream"))
        assertEquals("KBStream", tvdbHeaderSafe("\n", "KBStream"))
        assertEquals("a.b-c_d~e+/=", tvdbSafeToken("  a.b-c_d~e+/=  "))
        assertNull(tvdbSafeToken("abc\ndef"))
        assertNull(tvdbSafeToken("abc def"))
        assertNull(tvdbSafeToken(""))
        assertEquals(
            TvdbTokenStep.Mint,
            tvdbTokenStep(forceLogin = false, memory = "bad token", stored = "bad\ntoken")
        )
    }

    @Test
    fun `every TVDB URL template is braced and builds the real endpoint`() {
        val base = "https://api4.thetvdb.com/v4"
        val loginTemplate = "\${TvdbConfig.API_BASE}/login"
        assertTrue(
            "the login request uses the braced constant",
            client.contains(".url(\"$loginTemplate\")")
        )
        assertEquals(
            "the login URL is the real TVDB endpoint",
            "$base/login",
            loginTemplate.replace("\${TvdbConfig.API_BASE}", base)
        )
        val getTemplate = "\${TvdbConfig.API_BASE}/series/\$id/extended"
        assertTrue(
            "a representative GET uses the braced constant",
            client.contains("\"$getTemplate\"")
        )
        assertEquals(
            "the GET URL is the real TVDB endpoint",
            "$base/series/78874/extended",
            getTemplate.replace("\${TvdbConfig.API_BASE}", base).replace("\$id", "78874")
        )
        val bad = Regex("""\$[A-Z][A-Za-z0-9_]*\.[A-Z][A-Z0-9_]*""")
        val hits = repoFile("app/src/main/java").walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { index, line ->
                    if (bad.containsMatchIn(line)) "${file.name}:${index + 1}:$line" else null
                }
            }
            .toList()
        assertTrue("unbraced object constant templates remain: $hits", hits.isEmpty())
    }

    @Test
    fun `the client wires the frame, sanitized message, host and request guards`() {
        assertTrue(
            "the throwing frame and sanitized message ride LoginOutcome.Failed",
            client.contains("LoginOutcome.Failed(0, tvdbFailureClass(error)).copy(") &&
                client.contains("failureAt = tvdbThrowingFrame(error)") &&
                client.contains("failureMessage = tvdbSanitizedFailureMessage(")
        )
        assertTrue(
            "the login line carries the detail and the public host only",
            client.contains("if (failed.failureAt.isNotBlank()) append(\" at=\${failed.failureAt}\")") &&
                client.contains("if (failed.failureMessage.isNotBlank()) append(\" msg=\${failed.failureMessage}\")") &&
                client.contains("host=\${TvdbConfig.API_HOST}")
        )
        assertTrue(
            "login credentials are normalized before the payload is built",
            client.contains("val apiKey = tvdbRequestCredential(rawApiKey)") &&
                client.contains("val pin = if (rawPin.isBlank()) \"\" else {") &&
                client.contains("val payload = JSONObject().put(\"apikey\", apiKey)") &&
                client.contains("if (pin.isNotBlank()) payload.put(\"pin\", pin)")
        )
        assertTrue(
            "the User-Agent and bearer token are header-safe",
            client.contains("private val userAgent = tvdbHeaderSafe(TvdbConfig.USER_AGENT, \"KBStream\")") &&
                client.contains(".header(\"User-Agent\", userAgent)") &&
                client.contains(".takeIf { tvdbTokenShapeOk(it) }") &&
                client.contains("val token = tvdbSafeToken(")
        )
        assertTrue(
            "saved credentials are normalized at read too",
            config.contains("val API_HOST: String get() = API_BASE.substringAfter(\"://\").substringBefore('/')") &&
                config.contains("tvdbRequestCredential(AppPreferences.getTvdbApiKey(context))") &&
                config.contains("tvdbRequestCredential(AppPreferences.getTvdbPin(context))")
        )
        assertTrue(
            "the storage setters refuse an absurd key or PIN before writing",
            prefs.substringAfter("fun setTvdbApiKey(").substringBefore("fun getTvdbPin")
                .contains("if (apiKeyValueRejection(clean) != null) return") &&
                prefs.substringAfter("fun setTvdbPin(").substringBefore("fun markTvdbVerified")
                    .contains("if (apiKeyValueRejection(clean) != null) return")
        )
        assertTrue(
            "release keeps the app frame name readable",
            proguard.contains(
                "-keep class com.kennyb1201.kbstream.data.tvdb.TvdbApiClient { *; }"
            )
        )
    }
}
