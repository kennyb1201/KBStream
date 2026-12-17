package com.kennyb1201.kbstream.ui.player

import android.content.Context
import com.kennyb1201.kbstream.data.settings.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Explicit wrong-timing AniSkip downvote (spec 2026-12-16, F4.2).
 *
 * The only write this app ever makes to a skip service. It is fired only from
 * the viewer's long-press -> "Wrong timing" confirm, never from an implicit
 * non-press, and is fire-and-forget: no retry, no UI, no logs. The per-install
 * UUID is generated and stored locally by AppPreferences and travels only as a
 * request header, never in a URL or a log line.
 */
internal object AniSkipVote {

    suspend fun sendDownvote(context: Context, skipId: String?) {
        val id = skipId?.trim().orEmpty()
        if (id.isEmpty()) return
        val appContext = context.applicationContext
        val installId = runCatching {
            AppPreferences.getOrCreateAniSkipVoteInstallId(appContext)
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: return
        withContext(Dispatchers.IO) {
            runCatching {
                val request = aniSkipVoteRequest(id, installId)
                introDbHttpClient.newCall(request).execute().use { response ->
                    response.code
                }
            }
        }
    }
}

/** AniSkip's anonymous vote endpoint (api.aniskip.com/docs: POST vote/{skipId}). */
internal fun aniSkipVoteUrl(skipId: String): String =
    "https://api.aniskip.com/v2/skip-times/vote/${skipId.trim()}"

/** The only vote this app ever sends: explicit wrong-timing downvote. */
internal fun aniSkipDownvoteBody(): String = "{\"voteType\":\"downvote\"}"

/** The exact vote request: body carries only voteType, UUID is header-only. */
internal fun aniSkipVoteRequest(skipId: String, installId: String): Request =
    Request.Builder()
        .url(aniSkipVoteUrl(skipId))
        .post(aniSkipDownvoteBody().toRequestBody("application/json".toMediaType()))
        .header("Content-Type", "application/json")
        .header("X-Install-ID", installId)
        .header("User-Agent", INTRO_DB_USER_AGENT)
        .build()
