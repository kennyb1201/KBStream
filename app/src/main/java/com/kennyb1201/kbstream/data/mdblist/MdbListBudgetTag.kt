package com.kennyb1201.kbstream.data.mdblist

/**
 * The ledger's bucket name, in one place.
 *
 * `profileId|keyTag`, so one profile's spend can never be another's - and so
 * every reader of the ledger resolves the SAME bucket the interceptor counts
 * into.
 *
 * F0 of the 2026-12-13 tracker spec: the interceptor wrote into
 * `profileId|keyHash` while `isLocalBudgetSpent` and `localBudgetLine` read the
 * bare `keyHash`. Nothing ever counted into that bucket, so every diagnostics
 * paste read `budget=0/1000` - an empty bucket, not a spent key - and the two
 * readers that gate a write and describe the day both answered from it. This
 * function exists so the name is derived once; the client's
 * `budgetBucket` is the only caller, and the interceptor and the readers all go
 * through it.
 *
 * Pure, and no Android in the file, so the rule is unit tested rather than only
 * read out of a client this module's test suite cannot construct.
 */
internal object MdbListBudgetTag {

    /** The scope a device with no resolved profile counts under. */
    const val DEVICE = "device"

    /** The key hash is the ceiling identity; same key on two profiles shares it. */
    fun tag(profileId: String?, keyTag: String): String =
        keyTag.trim().ifBlank { DEVICE }

    /** The owner scope a bucket belongs to (the key hash itself). */
    fun profileOf(tag: String): String = tag.substringAfterLast('|').ifBlank { DEVICE }
}
