package com.kennyb1201.kbstream.data.sync

import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.ThreadContextElement
import kotlinx.coroutines.withContext

/**
 * Binds tracker legs and connect flows to the profile they started for.
 *
 * A coroutine that starts under profile A can keep running after the active
 * profile changes to B. Store lookups that resolve [ProfileStorage.activeProfileId]
 * at execution time would then read B's gates, accounts and tokens while the
 * pass still belongs to A. This binding travels with the coroutine and makes
 * those lookups answer A until the leg finishes.
 *
 * A null bound profile is the legacy (pre-profiles) scope and is still BOUND:
 * it must not fall through to the now-active profile.
 */
object ProfileBinding {

    private class Bound(val profileId: String?)

    private val current = ThreadLocal<Bound?>()

    /** Null when this thread is not inside a bound leg; the bound id otherwise. */
    fun boundProfileId(): String? = current.get()?.profileId

    fun isBound(): Boolean = current.get() != null

    fun <T> runWithProfile(profileId: String?, block: () -> T): T {
        val previous = current.get()
        current.set(Bound(profileId))
        try {
            return block()
        } finally {
            if (previous == null) current.remove() else current.set(previous)
        }
    }

    suspend fun <T> withProfile(profileId: String?, block: suspend () -> T): T =
        withContext(ProfileElement(profileId)) { block() }

    private class ProfileElement(
        private val profileId: String?
    ) : ThreadContextElement<Bound?> {

        override val key: CoroutineContext.Key<ProfileElement> = Key

        override fun updateThreadContext(context: CoroutineContext): Bound? {
            val previous = current.get()
            current.set(Bound(profileId))
            return previous
        }

        override fun restoreThreadContext(context: CoroutineContext, oldState: Bound?) {
            if (oldState == null) current.remove() else current.set(oldState)
        }

        companion object Key : CoroutineContext.Key<ProfileElement>
    }
}
