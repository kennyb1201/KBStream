package com.kennyb1201.kbstream.data.debrid

import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The account-status copy states and the identity-field boundary (spec F3). */
class TorBoxAccountStatusTest {

    private val zone = ZoneId.of("UTC")
    private val now = 1_800_000_000_000L
    private val day = 24 * 60 * 60_000L

    @Test
    fun `a subscribed account shows premium, expiry and key OK`() {
        val account = TorBoxAccount(
            plan = 2,
            isSubscribed = true,
            premiumExpiresAt = now + 20 * day
        )
        val line = TorBoxAccountRules.line(account, now, now, zone)
        assertTrue(line.contains("TorBox: Premium · expires "))
        assertTrue(line.endsWith(" · key OK"))
    }

    @Test
    fun `expiring within seven days uses the renew copy`() {
        val account = TorBoxAccount(
            plan = 1,
            isSubscribed = true,
            premiumExpiresAt = now + 3 * day
        )
        val line = TorBoxAccountRules.line(account, now, now, zone)
        assertTrue(line.contains("TorBox: Premium expires "))
        assertTrue(line.contains("renew on torbox.app to keep Cached sources working."))
    }

    @Test
    fun `plan zero is the Free plan and never invents tier names`() {
        val line = TorBoxAccountRules.line(
            TorBoxAccount(plan = 0, isSubscribed = false),
            now,
            now,
            zone
        )
        assertEquals("TorBox: Free plan · key OK", line)
        assertFalse(line.contains("Essential"))
    }

    @Test
    fun `an active cooldown appends the cooling-down copy`() {
        val line = TorBoxAccountRules.line(
            TorBoxAccount(0, false, cooldownUntil = now + 60_000L),
            now,
            now,
            zone
        )
        assertTrue(line.contains(" · cooling down until "))
    }

    @Test
    fun `an old cached answer is labelled by age, a fresh one is not`() {
        val account = TorBoxAccount(2, true, premiumExpiresAt = now + 30 * day)
        val fresh = TorBoxAccountRules.line(account, now - 2 * day, now, zone)
        assertTrue(fresh.contains("checked 2 days ago"))
        val recent = TorBoxAccountRules.line(account, now - day / 2, now, zone)
        assertFalse(recent.contains("checked"))
    }

    @Test
    fun `a transient failure keeps the last good answer, else says couldn't check`() {
        val account = TorBoxAccount(2, true, premiumExpiresAt = now + 30 * day)
        val cached = CachedTorBoxAccount(account, now)
        assertTrue(
            TorBoxAccountRules.failureLine(cached, now, zone).contains("TorBox: Premium")
        )
        assertEquals(
            "TorBox: couldn't check account status",
            TorBoxAccountRules.failureLine(null, now, zone)
        )
    }

    @Test
    fun `parser reads only status fields and handles ISO dates`() {
        val body = """{"success":true,"data":{"plan":2,"is_subscribed":true,
            "premium_expires_at":"2027-01-01T00:00:00Z","cooldown_until":null,
            "email":"secret@example.com","base_email":"base@example.com","auth_id":"id-1"}}"""
        val account = TorBoxAccountRules.parse(body)!!
        assertEquals(2, account.plan)
        assertTrue(account.isSubscribed)
        assertEquals(
            java.time.Instant.parse("2027-01-01T00:00:00Z").toEpochMilli(),
            account.premiumExpiresAt
        )
        assertNull(account.cooldownUntil)
        val encoded = TorBoxAccountRules.encodeCached(CachedTorBoxAccount(account, now))
        assertFalse(encoded.contains("secret"))
        assertFalse(encoded.contains("id-1"))
    }

    @Test
    fun `diagnostics line carries counts and states only`() {
        val line = TorBoxAccountRules.diagnosticLine(
            TorBoxAccount(0, false, cooldownUntil = now + 60_000L),
            "ok",
            now
        )
        assertEquals(
            "torbox.account plan=free expires_in_days=- cooldown=1 check=ok",
            line
        )
    }
}
