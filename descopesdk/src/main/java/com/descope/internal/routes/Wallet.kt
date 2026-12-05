package com.descope.internal.routes

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.credentials.CredentialManager
import androidx.credentials.DigitalCredential
import androidx.credentials.ExperimentalDigitalCredentialApi
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetDigitalCredentialOption
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import com.descope.internal.http.DescopeClient
import com.descope.internal.http.WalletFinishServerResponse
import com.descope.internal.others.with
import com.descope.sdk.DescopeWallet
import com.descope.types.AuthenticationResponse
import com.descope.types.DescopeException
import com.descope.types.DescopeWalletClaim
import com.descope.types.DescopeWalletDocument
import com.descope.types.SignInOptions
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.cancellation.CancellationException

internal const val WALLET_NO_PRESENTATION = "WalletNoPresentation"
internal const val WALLET_UNSUPPORTED = "WalletUnsupported"
internal const val WALLET_FAILED = "WalletFailed"

private const val GMS_PACKAGE = "com.google.android.gms"

// Copy of CredentialProviderPlayServicesImpl.MIN_GMS_APK_VERSION_DIGITAL_CRED (androidx.credentials 1.6.0), which is @RestrictTo
private const val MIN_GMS_VERSION_DIGITAL_CREDENTIALS = 243100000L

internal class Wallet(override val client: DescopeClient) : Route, DescopeWallet {
    override fun isSupported(context: Context): Boolean = isWalletSupported(context)

    @RequiresApi(Build.VERSION_CODES.P)
    override suspend fun signIn(context: Context, loginId: String, options: List<SignInOptions>?): AuthenticationResponse {
        if (!isSupported(context)) throw DescopeException.walletUnsupported
        val startResponse = client.walletSignInStart(loginId, getPackageOrigin(context, DescopeException.walletFailed), options)
        val presentation = presentWalletRequest(context, startResponse.requests)
        val jwtResponse = client.walletSignInFinish(startResponse.transactionId, presentation.protocol, presentation.response)
        return jwtResponse.convert()
    }

    @RequiresApi(Build.VERSION_CODES.P)
    override suspend fun enroll(context: Context, refreshJwt: String, claims: List<DescopeWalletClaim>): DescopeWalletDocument {
        if (!isSupported(context)) throw DescopeException.walletUnsupported
        val startResponse = client.walletEnrollStart(getPackageOrigin(context, DescopeException.walletFailed), claims, refreshJwt)
        val presentation = presentWalletRequest(context, startResponse.requests)
        val finishResponse = client.walletEnrollFinish(startResponse.transactionId, presentation.protocol, presentation.response)
        return finishResponse.convert()
    }

    @RequiresApi(Build.VERSION_CODES.P)
    override suspend fun verify(context: Context, claims: List<DescopeWalletClaim>): DescopeWalletDocument {
        if (!isSupported(context)) throw DescopeException.walletUnsupported
        val startResponse = client.walletVerifyStart(getPackageOrigin(context, DescopeException.walletFailed), claims)
        val presentation = presentWalletRequest(context, startResponse.requests)
        val finishResponse = client.walletVerifyFinish(startResponse.transactionId, presentation.protocol, presentation.response)
        return finishResponse.convert()
    }
}

private suspend fun presentWalletRequest(context: Context, requests: JSONArray): WalletResult.Presentation {
    return when (val result = performWalletRequest(context, requests)) {
        is WalletResult.Presentation -> result
        is WalletResult.Failure -> throw result.toException()
    }
}

internal fun WalletResult.Failure.toException(): DescopeException {
    val error = when (failure) {
        WALLET_NO_PRESENTATION -> DescopeException.walletCancelled
        WALLET_UNSUPPORTED -> DescopeException.walletUnsupported
        else -> DescopeException.walletFailed
    }
    return error.with(message = if (message.isNullOrEmpty()) reason else message, cause = cause)
}

internal fun WalletFinishServerResponse.convert() = DescopeWalletDocument(
    walletId = walletId,
    docType = docType,
    jurisdiction = jurisdiction,
    claims = claims,
    missing = missing,
)

internal sealed class WalletResult {
    class Presentation(val protocol: String, val response: String) : WalletResult()
    class Failure(val failure: String, val reason: String, val message: String? = null, val cause: Throwable? = null) : WalletResult()
}

// Only a positive result is cached, so a Play services update is picked up without restarting the app
@Volatile
private var walletSupported = false

internal fun isWalletSupported(context: Context): Boolean {
    if (!walletSupported) walletSupported = computeWalletSupport(context)
    return walletSupported
}

private fun computeWalletSupport(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
    return try {
        val gms = context.packageManager.getPackageInfo(GMS_PACKAGE, 0)
        val enabled = gms.applicationInfo?.enabled == true
        enabled && gms.longVersionCode >= MIN_GMS_VERSION_DIGITAL_CREDENTIALS
    } catch (_: Exception) {
        false
    }
}

@OptIn(ExperimentalDigitalCredentialApi::class)
internal suspend fun performWalletRequest(context: Context, requests: JSONArray): WalletResult {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return WalletResult.Failure(WALLET_UNSUPPORTED, "api_level")
    val activity = context.findActivity() ?: return WalletResult.Failure(WALLET_FAILED, "no_activity", "Context must be an Activity context")
    return try {
        val option = GetDigitalCredentialOption(JSONObject().put("requests", requests).toString())
        val result = CredentialManager.create(activity).getCredential(activity, GetCredentialRequest(listOf(option)))
        val credential = result.credential as? DigitalCredential ?: return WalletResult.Failure(WALLET_FAILED, "unexpected_credential")
        parseWalletCredential(credential.credentialJson)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        walletFailure(e)
    }
}

internal fun parseWalletCredential(credentialJson: String): WalletResult {
    val json = try {
        JSONObject(credentialJson)
    } catch (_: Exception) {
        return WalletResult.Failure(WALLET_FAILED, "invalid_credential")
    }
    val protocol = if (json.isNull("protocol")) "" else json.optString("protocol")
    val data = json.opt("data")
    if (protocol.isEmpty() || data == null || data == JSONObject.NULL) {
        return WalletResult.Failure(WALLET_FAILED, "missing_data")
    }
    return WalletResult.Presentation(protocol, data as? String ?: data.toString())
}

internal fun walletFailure(e: Exception): WalletResult.Failure = when (e) {
    is GetCredentialCancellationException -> WalletResult.Failure(WALLET_NO_PRESENTATION, "cancelled", e.errorMessage?.toString(), e)
    is NoCredentialException -> WalletResult.Failure(WALLET_NO_PRESENTATION, "no_credential", e.errorMessage?.toString(), e)
    is GetCredentialUnsupportedException, is GetCredentialProviderConfigurationException -> WalletResult.Failure(WALLET_UNSUPPORTED, e.type, e.errorMessage?.toString(), e)
    is GetCredentialException -> WalletResult.Failure(WALLET_FAILED, e.type, e.errorMessage?.toString(), e)
    else -> WalletResult.Failure(WALLET_FAILED, e.javaClass.simpleName, e.message, e)
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
