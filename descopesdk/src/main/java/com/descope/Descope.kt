@file:Suppress("DEPRECATION")

package com.descope

import android.content.Context
import android.net.Uri
import com.descope.sdk.DescopeAuth
import com.descope.sdk.DescopeConfig
import com.descope.sdk.DescopeEnchantedLink
import com.descope.sdk.DescopeFlow
import com.descope.sdk.DescopeMagicLink
import com.descope.sdk.DescopeOAuth
import com.descope.sdk.DescopeOtp
import com.descope.sdk.DescopePasskey
import com.descope.sdk.DescopePassword
import com.descope.sdk.DescopePush
import com.descope.sdk.DescopeRestoreCredentials
import com.descope.sdk.DescopeSdk
import com.descope.sdk.DescopeSso
import com.descope.sdk.DescopeTotp
import com.descope.sdk.DescopeWallet
import com.descope.session.DescopeSession
import com.descope.session.DescopeSessionManager

/**
 * Provides functions for working with the Descope API.
 *
 * This singleton object is provided as a convenience that should be suitable for most
 * app architectures. If you prefer a different approach you can also create an instance
 * of the [DescopeSdk] class instead.
 * 
 * - **Important**: Make sure to call the [setup] function when initializing your application.
 */
object Descope {
    /**
     * The setup of the `Descope` singleton.
     * 
     * Call this function when initializing you application.
     * **This function must be called before the [Descope] object can be used**
     *
     * For example:
     *
     *     Descope.setup(applicationContext, projectId = "DESCOPE_PROJECT_ID") {
     *         baseUrl = "https://my.app.com"
     *         if (BuildConfig.DEBUG) {
     *             logger = DescopeLogger.debugLogger
     *         }
     *     }
     *      
     * @param context The application context
     * @param projectId The Descope project ID
     * @param configure An optional closure that allows to finely configure the Descope SDK
     */
    fun setup(
        context: Context,
        projectId: String,
        configure: DescopeConfig.() -> Unit = {},
    ) {
        sdk = DescopeSdk(context, projectId, configure)
    }
    
    /**
     *  Manages the storage and lifetime of a [DescopeSession].
     *
     *  You can use this `DescopeSessionManager` object as a shared instance to manage
     *  authenticated sessions in your application.
     *
     *      val authResponse = Descope.otp.verify(DeliveryMethod.Email, "andy@example.com", "123456")
     *      val session = DescopeSession(authResponse)
     *      Descope.sessionManager.manageSession(session)
     *
     *  See the documentation for [DescopeSessionManager] for more details.
     */
    var sessionManager: DescopeSessionManager
        get() = sdk.sessionManager
        set(value) {
            sdk.sessionManager = value
        }

    /** Restoring sessions on new devices with Android's Restore Credentials. */
    val restoreCredentials: DescopeRestoreCredentials
        get() = sdk.restoreCredentials

    // Authentication functions that call the Descope API.

    /** Authenticate using an authentication flow */
    val flow: DescopeFlow
        get() = sdk.flow

    /** General functions. */
    val auth: DescopeAuth
        get() = sdk.auth

    /** Authentication with OTP codes via email or phone. */
    val otp: DescopeOtp
        get() = sdk.otp

    /** Authentication with TOTP codes. */
    val totp: DescopeTotp
        get() = sdk.totp

    /** Authentication with magic links. */
    val magicLink: DescopeMagicLink
        get() = sdk.magicLink

    /** Authentication with enchanted links. */
    val enchantedLink: DescopeEnchantedLink
        get() = sdk.enchantedLink

    /** Authentication with OAuth. */
    val oauth: DescopeOAuth
        get() = sdk.oauth

    /** Authentication with SSO. */
    val sso: DescopeSso
        get() = sdk.sso

    /** Authentication with passkeys. */
    val passkey: DescopePasskey
        get() = sdk.passkey

    /** Authentication with passwords. */
    val password: DescopePassword
        get() = sdk.password

    /** Authentication and verification with digital wallets. */
    val wallet: DescopeWallet
        get() = sdk.wallet

    /** Authentication with push notifications. */
    val push: DescopePush
        get() = sdk.push

    /**
     * Resumes an ongoing authentication that's waiting for an external authentication step.
     *
     * When a flow performs authentication via Magic Link, OAuth, SSO, or external
     * authentication at some point it will wait for the user to be redirected back to
     * the app via a deep link. The host application is expected to intercept the deep
     * link via App Links (or a custom scheme) and resume the running flow with it.
     *
     * You can do this by calling this function and passing the URI from the incoming
     * intent. For example, from your Activity.onNewIntent:
     *
     *     override fun onNewIntent(intent: Intent) {
     *         super.onNewIntent(intent)
     *         intent.data?.let { Descope.handleUri(it) }
     *     }
     *
     * - **Important**: This function must be called on the main thread, or it will throw
     * a [com.descope.types.DescopeException.flowSetup] error.
     *
     * @param uri The URI to use for resuming the authentication.
     * @return `true` when an ongoing authentication handled the URI or `false` to
     *   let the caller know that the function didn't handle it.
     */
    fun handleUri(uri: Uri): Boolean = sdk.handleUri(uri)

    // The underlying `DescopeSdk` object used by the `Descope` singleton.
    internal lateinit var sdk: DescopeSdk
    
    // Used internally to check if the singleton object has an actual sdk value.
    internal val isInitialized
        get() = this::sdk.isInitialized
}
