package com.kennyb1201.kbstream.data.sync

import com.kennyb1201.kbstream.BuildConfig
import com.kennyb1201.kbstream.data.network.BaseHttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Client for the `tv-pairing` Edge Function (spec 2026-12-16, F2).
 *
 * The TV keeps the pairing secret; only its SHA-256 hash is sent to `create`.
 * The secret is sent again on `poll` so the TV alone can claim the one-time
 * token hash after approval. Codes, secrets and token hashes are never logged.
 */
internal object TvPairingClient {

    sealed interface PollResult {
        data object Pending : PollResult
        data class Approved(val tokenHash: String) : PollResult
        data object Denied : PollResult
        data object Expired : PollResult
        data class Failed(val message: String) : PollResult
    }

    private val jsonType = "application/json".toMediaType()
    private val http by lazy {
        BaseHttpClient.derived {
            connectTimeout(15, TimeUnit.SECONDS)
            readTimeout(15, TimeUnit.SECONDS)
            writeTimeout(15, TimeUnit.SECONDS)
        }
    }

    private fun functionUrl(): String =
        BuildConfig.SUPABASE_URL.trimEnd('/') + "/functions/v1/tv-pairing"

    private fun post(
        body: JSONObject,
        bearer: String = BuildConfig.SUPABASE_ANON_KEY
    ): Pair<Int, JSONObject?> = runCatching {
        val request = Request.Builder()
            .url(functionUrl())
            .header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            .header("Authorization", "Bearer $bearer")
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .post(body.toString().toRequestBody(jsonType))
            .build()
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            val parsed = runCatching {
                if (text.isBlank()) null else JSONObject(text)
            }.getOrNull()
            response.code to parsed
        }
    }.getOrElse { 0 to null }

    private fun errorFrom(status: Int, body: JSONObject?): String =
        body?.optString("error")?.takeIf { it.isNotBlank() }
            ?: if (status == 0) {
                "Couldn't reach the sign-in service. Check your connection."
            } else {
                "TV sign-in isn't available right now. Use email and password."
            }

    suspend fun create(
        code: String,
        secretHash: String,
        deviceLabel: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("action", "create")
            .put("code", code)
            .put("secret_hash", secretHash)
            .put("device_label", deviceLabel.take(80))
        val (status, answer) = post(body)
        if (status in 200..299) {
            Result.success(Unit)
        } else {
            Result.failure(IllegalStateException(errorFrom(status, answer)))
        }
    }

    suspend fun poll(code: String, secret: String): PollResult = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("action", "poll")
            .put("code", code)
            .put("secret", secret)
        val (status, answer) = post(body)
        if (status !in 200..299 || answer == null) {
            return@withContext PollResult.Failed(errorFrom(status, answer))
        }
        when (answer.optString("status")) {
            "pending" -> PollResult.Pending
            "approved" -> {
                val hash = answer.optString("token_hash")
                if (hash.isBlank()) {
                    PollResult.Failed("This TV sign-in expired. Ask for a new QR code.")
                } else {
                    PollResult.Approved(hash)
                }
            }
            "denied" -> PollResult.Denied
            "expired" -> PollResult.Expired
            else -> PollResult.Failed(errorFrom(status, answer))
        }
    }

    suspend fun inspect(accessToken: String, code: String): Result<String?> =
        withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put("action", "inspect")
                .put("code", code)
            val (status, answer) = post(body, bearer = accessToken)
            if (status in 200..299) {
                Result.success(answer?.optString("device_label")?.takeIf { it.isNotBlank() })
            } else {
                Result.failure(IllegalStateException(errorFrom(status, answer)))
            }
        }

    suspend fun approve(
        accessToken: String,
        code: String,
        allow: Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("action", if (allow) "approve" else "deny")
            .put("code", code)
        val (status, answer) = post(body, bearer = accessToken)
        if (status in 200..299) {
            Result.success(Unit)
        } else {
            Result.failure(IllegalStateException(errorFrom(status, answer)))
        }
    }
}
