package com.kennyb1201.kbstream.data.sync

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.kennyb1201.kbstream.BuildConfig

/**
 * Phone Google sign-in through Credential Manager (spec 2026-12-16, F1).
 *
 * No browser and no deep link: the system sheet returns a Google ID token.
 * The nonce is fresh for every request; Google receives its SHA-256 hex and
 * Supabase receives the raw value, so the backend can verify the bind.
 */
internal object GoogleSignIn {

    sealed interface Result {
        data class Success(val idToken: String, val rawNonce: String) : Result
        data object Cancelled : Result
        data class Failed(val message: String) : Result
    }

    suspend fun requestIdToken(context: Context): Result {
        if (!SyncAuthRules.googleConfigured(BuildConfig.GOOGLE_WEB_CLIENT_ID)) {
            return Result.Failed(SyncAuthRules.PROVIDER_DISABLED_COPY)
        }
        val nonce = SyncAuthRules.newNonce()
        return try {
            val option = GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_WEB_CLIENT_ID)
                .setNonce(nonce.hashedHex)
                .build()
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(option)
                .build()
            val response = CredentialManager.create(context)
                .getCredential(context = context, request = request)
            val credential = response.credential
            if (credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                return Result.Failed(SyncAuthRules.GOOGLE_FAILED_COPY)
            }
            val googleCredential = GoogleIdTokenCredential.createFrom(credential.data)
            val token = googleCredential.idToken
            if (token.isBlank()) {
                Result.Failed(SyncAuthRules.GOOGLE_FAILED_COPY)
            } else {
                Result.Success(token, nonce.raw)
            }
        } catch (e: GetCredentialCancellationException) {
            Result.Cancelled
        } catch (e: NoCredentialException) {
            Result.Failed(SyncAuthRules.GOOGLE_NO_ACCOUNT_COPY)
        } catch (e: GetCredentialException) {
            Result.Failed(
                SyncAuthRules.googleSignInErrorCopy(e.type + " " + e.javaClass.simpleName)
            )
        } catch (e: Exception) {
            Result.Failed(SyncAuthRules.GOOGLE_FAILED_COPY)
        }
    }
}
