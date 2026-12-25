package com.kennyb1201.kbstream.ui.simkl

import androidx.annotation.StringRes
import com.kennyb1201.kbstream.R

/**
 * The parent-PIN gate's sentence, in one place for every surface that shows it
 * (2026-11-17; same split as [SimklDisconnectCopy]; Trackers F: string resource).
 */
internal object SimklParentPinCopy {

    /** Shown for a link AND for a disconnect; the link's dialog says the rest. */
    @StringRes val MISSING: Int = R.string.simkl_parent_pin_missing
}
