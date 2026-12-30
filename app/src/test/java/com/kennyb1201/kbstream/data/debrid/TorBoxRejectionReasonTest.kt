package com.kennyb1201.kbstream.data.debrid

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Named resolve failures (2026-12-03).
 *
 * The second-device report was "spinner, then nothing". Every failure on this
 * path answered null and printed only the exception's class name, because a
 * message can carry the API key (a `requestdl` URL does) - so a refused stream
 * and a broken one looked identical, and the paste had nothing to say.
 *
 * `TorBoxResolve.Rejection` is the exception to that rule: its text is composed
 * by the object itself, from a route, a status code and TorBox's own error code.
 * This file pins both halves - that only a real error code is ever read out of a
 * response, and that only a `Rejection`'s message is ever printed.
 */
class TorBoxRejectionReasonTest {

    private fun source(path: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    return File(candidate, "com/kennyb1201/kbstream/$path").readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private fun resolve() = source("data/debrid/TorBoxResolve.kt")

    @Test
    fun `the error code is read, and nothing else is`() {
        assertEquals(
            "the documented field",
            "ACTIVE_LIMIT",
            TorBoxResolve.errorCodeOf("""{"success":false,"error":"ACTIVE_LIMIT","detail":"x"}""")
        )
        assertEquals(
            "and the fallback spelling",
            "COOLDOWN_LIMIT",
            TorBoxResolve.errorCodeOf("""{"code":"COOLDOWN_LIMIT"}""")
        )
        assertNull(
            "prose is not a code",
            TorBoxResolve.errorCodeOf("""{"detail":"You have hit your plan limit"}""")
        )
        assertNull(
            "TorBox spells them upper case; anything else is not one",
            TorBoxResolve.errorCodeOf("""{"error":"active_limit"}""")
        )
        assertNull("no body, no code", TorBoxResolve.errorCodeOf(null))
        assertNull("html is not json", TorBoxResolve.errorCodeOf("<html>502</html>"))
        assertNull(
            "an object where a code should be is not a code",
            TorBoxResolve.errorCodeOf("""{"error":{"code":"ACTIVE_LIMIT"}}""")
        )
    }

    @Test
    fun `only the reason this object wrote reaches the trace`() {
        val body = resolve()
        val reasonOf = body.substringAfter("private fun reasonOf(error: Throwable)")
            .substringBefore("/**")
        assertTrue(
            "a Rejection is printed by its message",
            reasonOf.contains("(error as? Rejection)?.message")
        )
        assertTrue(
            "and anything else by its type, never its message",
            reasonOf.contains("?: error.javaClass.simpleName")
        )
        assertFalse(
            "the old shape printed the class name for every failure, including a " +
                "Rejection - which is the same silence this replaced",
            reasonOf.contains("it.javaClass.simpleName")
        )
    }

    @Test
    fun `the minting route names its refusal`() {
        val once = resolve().substringAfter("private suspend fun requestDownloadOnce(")
            .take(1600)
        assertTrue(
            "requestdl is the route a second stream fails on, so it must say why",
            once.contains("throw Rejection(failureName(\"requestdl\", response.code, text))")
        )
        assertTrue(
            "and a body without a link is its own named failure",
            once.contains("?: throw Rejection(\"requestdl body had no link\")")
        )
        assertFalse(
            "no raw exception text: it is the one thing that can carry the key",
            once.contains("IllegalStateException(")
        )
    }
}
