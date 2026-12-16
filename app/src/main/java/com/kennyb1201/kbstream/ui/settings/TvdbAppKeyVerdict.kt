package com.kennyb1201.kbstream.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.tvdb.TvdbApiClient
import com.kennyb1201.kbstream.data.tvdb.TvdbAppKeyState
import com.kennyb1201.kbstream.data.tvdb.TvdbConfig
import com.kennyb1201.kbstream.data.tvdb.TvdbCredentials
import com.kennyb1201.kbstream.data.tvdb.TvdbKeyLeg
import com.kennyb1201.kbstream.data.tvdb.TvdbProbeResult
import com.kennyb1201.kbstream.data.tvdb.TvdbVerifyStatus
import com.kennyb1201.kbstream.data.tvdb.tvdbAppKeyState

/**
 * The built-in TVDB app key's verdict, shared by the TV and phone Settings
 * screens (F0/F1 follow-up 2, 2026-12-15; lifted out for the phone rows in
 * follow-up 4).
 *
 * The pair is the built-in leg - the app's key with no PIN - and the verdict is
 * kept under its digest like the user pair's. It is probed lazily: once per key
 * and profile when nothing is remembered yet. A Detail read with the built-in
 * leg records the same verdict (TvdbApiClient), so whichever surface asks first
 * pays for the call and the other reads the cache. An unreachable probe proves
 * nothing, so the next open tries again. Never a value, and never logged.
 */
@Composable
internal fun rememberTvdbAppKeyVerdict(): TvdbAppKeyState {
    val context = LocalContext.current
    val profileRowKey = rememberProfileRowKey()
    val pair = remember { TvdbCredentials(TvdbConfig.apiKey, "", TvdbKeyLeg.BUILTIN) }
    var tvdbAppKeyStatus by remember(profileRowKey) {
        mutableStateOf(
            if (pair.apiKey.isBlank()) TvdbVerifyStatus.UNCHECKED
            else AppPreferences.tvdbVerifyStatus(context, pair.fingerprint)
        )
    }
    // Last transport failure class for the app key (F3): shown as TVDB
    // unreachable instead of "Not checked yet". Cleared by a real verdict.
    var tvdbAppKeyUnreachable by remember(profileRowKey) {
        mutableStateOf(
            if (pair.apiKey.isBlank()) null
            else AppPreferences.tvdbUnreachableClass(context, pair.fingerprint)
        )
    }
    var tvdbAppKeyChecking by remember { mutableStateOf(false) }
    LaunchedEffect(profileRowKey, tvdbAppKeyStatus) {
        if (pair.apiKey.isBlank() || tvdbAppKeyStatus != TvdbVerifyStatus.UNCHECKED) {
            return@LaunchedEffect
        }
        tvdbAppKeyChecking = true
        val probe = TvdbApiClient.probe(pair.apiKey, pair.pin)
        when (probe.result) {
            TvdbProbeResult.WORKING -> {
                AppPreferences.markTvdbVerified(context, pair.fingerprint)
                tvdbAppKeyUnreachable = null
                tvdbAppKeyStatus = TvdbVerifyStatus.WORKING
            }
            TvdbProbeResult.REJECTED -> {
                AppPreferences.markTvdbRejected(context, pair.fingerprint)
                tvdbAppKeyUnreachable = null
                tvdbAppKeyStatus = TvdbVerifyStatus.REJECTED
            }
            TvdbProbeResult.UNREACHABLE -> {
                val reason = probe.errorClass ?: "unknown"
                AppPreferences.markTvdbUnreachable(context, pair.fingerprint, reason)
                tvdbAppKeyUnreachable = reason
            }
        }
        tvdbAppKeyChecking = false
    }
    return tvdbAppKeyState(
        pair.apiKey,
        tvdbAppKeyStatus,
        tvdbAppKeyChecking,
        tvdbAppKeyUnreachable
    )
}
