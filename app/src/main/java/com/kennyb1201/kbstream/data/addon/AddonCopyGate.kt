package com.kennyb1201.kbstream.data.addon

import com.kennyb1201.kbstream.data.sync.ProfileManager

/**
 * Addons Batch A copy-from-profile gate. Credentials move with add-ons, so a
 * PIN-protected source profile must be verified through the shared Profiles
 * verify path BEFORE its add-on blob is read. A missing/wrong PIN reads nothing.
 */
object AddonCopyGate {

    fun requiresPin(source: ProfileManager.Profile): Boolean =
        ProfileManager.hasPin(source)

    fun verify(source: ProfileManager.Profile, pin: String?): Boolean {
        if (!requiresPin(source)) return true
        if (pin.isNullOrBlank()) return false
        return ProfileManager.verifyPin(source, pin.trim())
    }

    /**
     * Reads the source's add-ons only after [verify] succeeds. On refusal this
     * returns empty without touching the source store, so no credential is read.
     */
    fun sourceAddons(
        manager: AddonManager,
        source: ProfileManager.Profile,
        pin: String?
    ): List<InstalledAddon> =
        if (verify(source, pin)) manager.installedAddonsFor(source.id) else emptyList()
}
