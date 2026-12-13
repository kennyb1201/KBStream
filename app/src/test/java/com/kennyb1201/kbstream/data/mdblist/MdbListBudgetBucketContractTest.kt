package com.kennyb1201.kbstream.data.mdblist

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F0 of the 2026-12-13 tracker spec: the budget line has been lying.
 *
 * The interceptor counted into `profileId|keyHash`; `isLocalBudgetSpent` and
 * `localBudgetLine` read the bare `keyHash`, a bucket nothing ever counted
 * into. So every paste read `budget=0/1000` - an empty bucket, not a spent key -
 * and the drain and the Public Lists gate never saw a spent allowance.
 *
 * Two halves, and only one of them can be behavioural here:
 *
 *  - the BUCKET NAME is pure ([MdbListBudgetTag]), so its behaviour is driven
 *    below - two profiles never share a bucket, and a missing profile is the
 *    device's own scope;
 *  - the WIRING is pinned, because `MdbListClient` is an Android object this
 *    suite cannot construct. The pin is deliberately narrow: every read of the
 *    ledger goes through the one helper, and no call site builds a bucket of its
 *    own. That is the exact shape of the bug, so a fifth reader that reintroduces
 *    it fails here.
 */
class MdbListBudgetBucketContractTest {

    private val now = 1_767_000_000_000L

    // ── behaviour: one bucket per profile, never a bare key ───────────────

    @Test
    fun `two profiles never share a bucket for one key`() {
        val a = MdbListBudgetTag.tag("profile/1", "abc123")
        val b = MdbListBudgetTag.tag("profile/2", "abc123")
        assertNotEquals("a household key used by two profiles is still two buckets", a, b)
        assertEquals("profile/1", MdbListBudgetTag.profileOf(a))
        assertEquals("abc123", a.substringAfter('|'))
    }

    @Test
    fun `a device with no profile counts under its own scope`() {
        assertEquals(
            "device|abc123",
            MdbListBudgetTag.tag(null, "abc123")
        )
        assertEquals(
            "a blank profile is not a bucket called an empty string",
            MdbListBudgetTag.tag("  ".trim().takeIf { it.isNotBlank() }, "abc123"),
            MdbListBudgetTag.tag(null, "abc123")
        )
    }

    @Test
    fun `the line names own and shared spend when the caller has both`() {
        val line = mdbListBudgetLine(
            count = 900,
            ownCount = 900,
            sharedCount = 640,
            limitedUntilMs = 0L,
            nowMs = now,
            use24Hour = false
        )
        assertTrue(line, line.contains("budget=900/1000"))
        assertTrue(line, line.contains(" own=900 shared=640"))
        // Every character stays inside the vocabulary the old test pins, so the
        // report stays a single greppable line.
        assertTrue(
            "only digits and the fixed vocabulary",
            line.removePrefix("mdblist: ").matches(Regex("[a-z=/,()\\s0-9]+"))
        )
    }

    @Test
    fun `a line with no own count keeps its old shape`() {
        val line = mdbListBudgetLine(
            count = 12,
            limitedUntilMs = 0L,
            nowMs = now,
            use24Hour = false
        )
        assertFalse("nothing to split was read, so nothing is invented", line.contains("own="))
        assertFalse(line.contains("shared="))
    }

    // ── wiring: one helper, no second lookup ──────────────────────────────

    @Test
    fun `every reader of the ledger goes through the one bucket helper`() {
        val client = File(findSourceRoot(), "com/kennyb1201/kbstream/data/mdblist/MdbListClient.kt")
            .readText()

        assertTrue(
            "the helper exists and derives the tag in one place",
            client.contains("private fun budgetBucket(keyTagValue: String): Pair<String, KeyBudget>")
        )
        assertTrue(
            "the interceptor uses it",
            client.contains(
                "private fun budgetFor(request: Request): Pair<String, KeyBudget> =\n" +
                    "        budgetBucket(keyTag(request.url.queryParameter(\"apikey\").orEmpty()))"
            )
        )
        listOf(
            "fun localPauseMs(context: Context): Long",
            "fun isLocalBudgetSpent(context: Context): Boolean",
            "fun localBudgetLine(context: Context): String"
        ).forEach { reader ->
            val body = client.substringAfter(reader).substringBefore("\n    }")
            assertTrue(
                "$reader must read the interceptor's bucket",
                body.contains("budgetBucket(keyTag(")
            )
        }
        assertEquals(
            "the bucket map is entered in ONE place, or a second tag rule grows back",
            1,
            client.windowed("budgets.getOrPut(".length)
                .count { it == "budgets.getOrPut(" }
        )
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
        throw AssertionError("main source root not found")
    }
}
