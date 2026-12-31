package com.descope.internal.routes

import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.ClearCredentialStateRequest.Companion.TYPE_CLEAR_RESTORE_CREDENTIAL
import androidx.credentials.CreateRestoreCredentialRequest
import androidx.credentials.CreateRestoreCredentialResponse
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetRestoreCredentialOption
import androidx.credentials.RestoreCredential
import androidx.credentials.exceptions.ClearCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.NoCredentialException
import androidx.credentials.exceptions.restorecredential.E2eeUnavailableException
import com.descope.internal.http.DescopeClient
import com.descope.internal.others.with
import com.descope.sdk.DescopeLogger.Level.Error
import com.descope.sdk.DescopeLogger.Level.Info
import com.descope.sdk.DescopeRestoreCredentials
import com.descope.types.AuthenticationResponse
import com.descope.types.DescopeException
import com.descope.types.RefreshResponse

internal class RestoreCredentials(override val client: DescopeClient) : Route, DescopeRestoreCredentials {
    override suspend fun register(context: Context, refreshJwt: String): RefreshResponse {
        if (!isWebAuthnSupported) throw DescopeException.restoreCredentialsFailed.with(message = "Restore credentials require Android 9 or later")
        val startResponse = client.restoreCredentialsRegisterStart(refreshJwt)
        val registerResponse = createRestoreCredentials(context, startResponse.options)
        return client.restoreCredentialsRegisterFinish(startResponse.transactionId, registerResponse, refreshJwt).toRefreshResponse()
    }

    override suspend fun restore(context: Context): AuthenticationResponse? {
        if (!isWebAuthnSupported) return null
        val startResponse = client.restoreCredentialsRestoreStart()
        val assertionResponse = getRestoreCredentials(context, startResponse.options) ?: return null
        val jwtResponse = try {
            client.restoreCredentialsRestoreFinish(startResponse.transactionId, assertionResponse)
        } catch (e: DescopeException) {
            if (e != DescopeException.restoreCredentialsRejected) throw e
            log(Info, "Clearing restore credentials for a session that can't be restored")
            try {
                clear(context)
            } catch (e: DescopeException) {
                log(Error, "Failed to clear restore credentials", e)
            }
            return null
        }
        return jwtResponse.convert()
    }

    override suspend fun clear(context: Context) {
        if (!isWebAuthnSupported) return
        clearRestoreCredentials(context)
    }
}

suspend fun createRestoreCredentials(context: Context, options: String): String {
    val publicKey = convertOptions(options)
    try {
        val credentialManager = CredentialManager.create(context)
        val result = try {
            credentialManager.createCredential(context, CreateRestoreCredentialRequest(publicKey))
        } catch (_: E2eeUnavailableException) {
            // cloud backups require end to end encryption so allow only direct transfers between devices
            credentialManager.createCredential(context, CreateRestoreCredentialRequest(publicKey, isCloudBackupEnabled = false))
        }
        return (result as CreateRestoreCredentialResponse).responseJson
    } catch (e: Exception) {
        throw DescopeException.restoreCredentialsFailed.with(message = "Failed to create restore credentials", cause = e)
    }
}

suspend fun getRestoreCredentials(context: Context, options: String): String? {
    val publicKey = convertOptions(options)
    try {
        val request = GetCredentialRequest(listOf(GetRestoreCredentialOption(publicKey)))
        val result = CredentialManager.create(context).getCredential(context, request)
        return (result.credential as RestoreCredential).authenticationResponseJson
    } catch (_: NoCredentialException) {
        return null
    } catch (_: GetCredentialProviderConfigurationException) {
        // devices without Google Play services can't have restore credentials
        return null
    } catch (e: Exception) {
        throw DescopeException.restoreCredentialsFailed.with(message = "Failed to get restore credentials", cause = e)
    }
}

suspend fun clearRestoreCredentials(context: Context) {
    try {
        CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest(TYPE_CLEAR_RESTORE_CREDENTIAL))
    } catch (_: ClearCredentialProviderConfigurationException) {
        // devices without Google Play services can't have restore credentials
    } catch (e: Exception) {
        throw DescopeException.restoreCredentialsFailed.with(message = "Failed to clear restore credentials", cause = e)
    }
}
