package com.kennyb1201.kbstream.data.addon

import com.kennyb1201.kbstream.data.sync.KidsTimeGuard
import com.kennyb1201.kbstream.data.sync.ProfileManager

/**
 * Addons Batch A destination lock. Kids lock hides or view-only-locks the
 * manager itself, not only the doors that lead to it. A restored route, a
 * profile switch while open, or a crafted backup all pass the same check.
 */
object AddonsGuard {

    fun isKids(profile: ProfileManager.Profile?): Boolean =
        profile?.kidsMaxAge != null

    fun hidden(profile: ProfileManager.Profile?): Boolean =
        isKids(profile) && profile?.kidsHideAddons == true

    fun viewOnly(profile: ProfileManager.Profile?): Boolean =
        isKids(profile) && profile?.kidsHideAddons == false

    fun canMutate(profile: ProfileManager.Profile?, sessionUnlocked: Boolean): Boolean =
        !isKids(profile) || sessionUnlocked

    /**
     * Verifies the parent unlock. Uses the shared Profiles/KidsTimeGuard path:
     * the TV parent PIN when one is set, otherwise the profile's own PIN.
     */
    fun verifyUnlock(profile: ProfileManager.Profile?, pin: String): Boolean {
        if (pin.isBlank()) return false
        if (KidsTimeGuard.hasParentPin()) {
            return KidsTimeGuard.verifyParentPin(pin)
        }
        val target = profile ?: return false
        return ProfileManager.hasPin(target) && ProfileManager.verifyPin(target, pin)
    }
}
