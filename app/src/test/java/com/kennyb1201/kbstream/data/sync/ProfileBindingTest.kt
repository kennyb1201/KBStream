package com.kennyb1201.kbstream.data.sync

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch A1: profile binding travels with the coroutine and keeps legacy bound. */
class ProfileBindingTest {

    @Test
    fun `a bound profile survives nested calls and restores the previous binding`() = runBlocking {
        assertFalse(ProfileBinding.isBound())
        val outer = ProfileBinding.withProfile("kids") {
            ProfileBinding.isBound() to ProfileBinding.boundProfileId()
        }
        assertTrue(outer.first)
        assertEquals("kids", outer.second)

        val restored = ProfileBinding.withProfile("kids") {
            ProfileBinding.withProfile("profile-1") {
                ProfileBinding.boundProfileId()
            }
            ProfileBinding.boundProfileId()
        }
        assertEquals("kids", restored)
        assertFalse(ProfileBinding.isBound())
    }

    @Test
    fun `a bound legacy null profile is distinct from no binding`() = runBlocking {
        val legacy = ProfileBinding.withProfile(null) {
            ProfileBinding.isBound() to ProfileBinding.boundProfileId()
        }
        assertTrue("legacy null is still a bound profile", legacy.first)
        assertNull(legacy.second)
        assertFalse(ProfileBinding.isBound())

        val run = ProfileBinding.runWithProfile(null) {
            ProfileBinding.isBound() to ProfileBinding.boundProfileId()
        }
        assertTrue(run.first)
        assertNull(run.second)
    }

    @Test
    fun `a thread-local binding is restored after a non-suspending call`() {
        val seen = ProfileBinding.runWithProfile("departed") {
            ProfileBinding.runWithProfile("profile-1") {
                ProfileBinding.boundProfileId()
            }
            ProfileBinding.boundProfileId()
        }
        assertEquals("departed", seen)
        assertFalse(ProfileBinding.isBound())
    }
}
