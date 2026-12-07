package com.kennyb1201.kbstream.ui.detail

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The movie deep link's resume wait, bounded.
 *
 * Audit 2026-12-07. A hand-off's splash is drawn over the app until the player
 * opens, so every wait inside it is a wait the viewer cannot see past. The series
 * half of the Detail deep link got its exits one at a time - an empty season, a
 * failed listing, and the root id's own timeout - but a MOVIE deep link still
 * waited on `resumeInfo` with no way out: that row is what makes the press a
 * resume, and a history read that never published it parked the splash for good,
 * with no player behind it.
 *
 * The fix keeps the wait (a resume point is the point of the press) and bounds it:
 * after MOVIE_RESUME_WAIT_MS the delivery runs on the page's own target, which is
 * what the Play button beside it would have played.
 *
 * Read from the source: the delivery is a Compose effect over ViewModel flows,
 * which needs a device to exercise. What a JVM test can check is that the bound
 * exists, that it starts only for a deep-linked press, that its expiry re-runs
 * the delivery, and that the gate actually reads it.
 */
class DetailMovieResumeWaitTest {

    private val detail by lazy { read("com/kennyb1201/kbstream/ui/detail/DetailScreen.kt") }

    @Test
    fun `the wait has a bound, shaped like the root id's own timeout`() {
        assertTrue(
            "5 s is the shape the root id already uses; a second number would make " +
                "the two waits disagree about how long a press may take",
            detail.contains("private const val MOVIE_RESUME_WAIT_MS = 5_000L")
        )
    }

    @Test
    fun `the timer starts only for a deep-linked press`() {
        assertTrue(
            "every other way in either has its resume row already or does not want " +
                "one, and a series has its own exits",
            detail.contains(
                "if (initialTarget == null || normalizedType == \"series\") return@LaunchedEffect"
            )
        )
        assertTrue(
            "and expiring is what lets the delivery run without a resume row",
            detail.contains("delay(MOVIE_RESUME_WAIT_MS)") &&
                detail.contains("resumeWaitExpired = true")
        )
    }

    @Test
    fun `the delivery is keyed on the bound, or it would never re-run`() {
        assertTrue(
            "a failed load taught this lesson on the episode list: a gate whose own " +
                "expiry is not a key parks the press forever",
            detail.contains("resumeWaitExpired\n            ) {")
        )
    }

    @Test
    fun `the resume row is still waited for, just not forever`() {
        assertTrue(
            "the wait itself stays, and the bound ends it",
            detail.contains("resumeInfo == null &&") &&
                detail.contains("!resumeWaitExpired")
        )
    }

    private fun read(path: String): String {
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
}
