package com.kennyb1201.kbstream.ui.onboarding

import android.content.Context
import android.content.Intent
import android.net.Uri

/** The real public pages linked at account creation. */
object LegalLinks {
    const val PRIVACY_URL = "https://github.com/kennyb1201/KBStream/blob/main/PRIVACY.md"
    const val TERMS_URL = "https://github.com/kennyb1201/KBStream/blob/main/TERMS.md"

    fun open(context: Context, url: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
    }
}
