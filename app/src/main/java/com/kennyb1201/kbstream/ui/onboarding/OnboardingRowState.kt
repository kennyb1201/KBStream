package com.kennyb1201.kbstream.ui.onboarding

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kennyb1201.kbstream.data.addon.AddonManager
import com.kennyb1201.kbstream.data.anime.AniListAuth
import com.kennyb1201.kbstream.data.anime.AniListConnectionState
import com.kennyb1201.kbstream.data.bingecat.BingeCatRepository
import com.kennyb1201.kbstream.data.iptv.PlaylistSources
import com.kennyb1201.kbstream.data.kitsu.KitsuAuth
import com.kennyb1201.kbstream.data.kitsu.KitsuConnectionState
import com.kennyb1201.kbstream.data.mal.MalAuth
import com.kennyb1201.kbstream.data.mal.MalConnectionState
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.simkl.SimklRepository
import com.kennyb1201.kbstream.data.sync.PrefsPayloadApplier
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.data.trakt.TraktRepository

/** Lets Settings reopen onboarding without clearing any account or source state. */
object OnboardingReplayTrigger {
    private val _requested = kotlinx.coroutines.flow.MutableStateFlow(false)
    val requested: kotlinx.coroutines.flow.StateFlow<Boolean> = _requested

    fun request() {
        _requested.value = true
    }

    fun clear() {
        _requested.value = false
    }
}

/** Real-store completion state for the onboarding setup rows (no shadow flags). */
data class OnboardingRowStates(
    val addons: Boolean = false,
    val liveTv: Boolean = false,
    val simkl: Boolean = false,
    val trakt: Boolean = false,
    val bingecat: Boolean = false,
    val anime: Boolean = false
)

@Composable
internal fun rememberOnboardingRowStates(): OnboardingRowStates {
    val context = LocalContext.current
    val profileId by ProfileManager.activeProfile.collectAsStateWithLifecycle()
    val syncedRevision by PrefsPayloadApplier.revision.collectAsStateWithLifecycle()
    val addons by AddonManager.getInstance(context).installedAddons
        .collectAsStateWithLifecycle()
    var resumeRevision by remember { mutableStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumeRevision++ }

    return remember(
        context,
        profileId?.id,
        syncedRevision,
        resumeRevision,
        addons.size
    ) {
        readOnboardingRowStates(context)
    }
}

internal fun readOnboardingRowStates(context: Context): OnboardingRowStates {
    val addonsDone = runCatching {
        AddonManager.getInstance(context).installedAddons.value.isNotEmpty()
    }.getOrDefault(false)

    val liveDone = runCatching {
        val prefs = Prefs.file(
            context.applicationContext,
            ProfileStorage.prefsName(context.applicationContext, "iptv_prefs")
        )
        val rows = PlaylistSources.rows(
            playlistUrl = prefs.getString("playlist_url", "").orEmpty(),
            playlistName = prefs.getString("playlist_name", "").orEmpty(),
            extraPlaylistUrls = prefs.getString("extra_playlist_urls", "").orEmpty()
        )
        rows.isNotEmpty()
    }.getOrDefault(false)

    val simklDone = runCatching {
        SimklRepository.getInstance(context).hasToken()
    }.getOrDefault(false)

    val traktDone = runCatching {
        TraktRepository.getInstance(context).hasToken()
    }.getOrDefault(false)

    val bingeCatDone = runCatching {
        BingeCatRepository.getInstance(context).hasToken()
    }.getOrDefault(false)

    val animeDone = runCatching {
        AniListAuth.connectionState(context) == AniListConnectionState.Connected ||
            KitsuAuth.connectionState(context) == KitsuConnectionState.Connected ||
            MalAuth.connectionState(context) == MalConnectionState.Connected
    }.getOrDefault(false)

    return OnboardingRowStates(
        addons = addonsDone,
        liveTv = liveDone,
        simkl = simklDone,
        trakt = traktDone,
        bingecat = bingeCatDone,
        anime = animeDone
    )
}
