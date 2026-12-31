# Descope SDK for Android

The Descope SDK for Android provides convenient access
to the Descope user management and authentication APIs for applications
written for Android. You can read more on the [Descope Website](https://descope.com).

## Setup

Add the following to your `build.gradle` dependencies:

```groovy
implementation 'com.descope:descope-kotlin:0.26.0' // x-release-please-version
```

## Quickstart

A Descope `Project ID` is required to initialize the SDK. Find it
on the [project page](https://app.descope.com/settings/project) in
the Descope Console.

```kotlin
import com.descope.Descope

// Application on create
override fun onCreate() {
    Descope.setup(this, projectId = "<Your-Project-Id>")

    // Optionally, you can configure your SDK to your needs
    Descope.setup(this, projectId = "<Your-Project-Id>") {
        // set a custom base URL (needs to be set up in the Descope console)
        baseUrl = "https://my.app.com"
        // enable the logger
        if (BuildConfig.DEBUG) {
            logger = DescopeLogger.debugLogger
        }
    }
}
```

Authenticate the user in your application by starting one of the
authentication methods. For example, let's use OTP via email:

```kotlin
// sends an OTP code to the given email address
Descope.otp.signUp(method = DeliveryMethod.Email, loginId = "andy@example.com")
```

Finish the authentication by verifying the OTP code the user entered:

```kotlin
val authResponse = try {
    // if the user entered the right code the authentication is successful
    Descope.otp.verify(method = DeliveryMethod.Email, loginId = "andy@example.com", code = code)
} catch (e: DescopeException) {
    // Here's an example of how a typical error would be handled
    when(e) {
        // handle one or more kinds of errors where we don't
        // need to use the actual error object
        DescopeException.wrongOtpCode,
        DescopeException.invalidRequest -> showBadCodeAlert()

        // handle a specific kind of error and do something
        // with the [DescopeException] object
        DescopeException.networkError -> {
            logError("A network error has occurred", e.desc, e.cause)
            showNetworkErrorRetry()
        }

        // handle any other scenario
        else -> {
            logError("Unexpected authentication failure: $e")
            showUnexpectedErrorAlert(e)
        }
    }    
}
// we create a DescopeSession object that represents an authenticated user session
val session = DescopeSession(authResponse)

// the session manager automatically takes care of persisting the session
// and refreshing it as needed
Descope.sessionManager.manageSession(session)
```

On the next application launch check if there's a logged in user to
decide which screen to show:

```kotlin
// check if we have a valid session from a previous launch and that it hasn't expired yet
val session = Descope.sessionManager.session
if (session != null && !session.refreshToken.isExpired) {
    // Show main UI
} else {
    // Show login UI
}
```

Use the active session to authenticate outgoing API requests to the
application's backend:

```kotlin
try {
    val connection = url.openConnection() as HttpsURLConnection
    connection.setAuthorization(Descope.sessionManager)
} catch (e: DescopeException) {
    // Handle errors here
}
```

## Error Handling

Any and all API calls performed by the Descope SDK can fail for various
reasons. In the event of either a technical, i.e. network related, or
logical error occur, a `DescopeException` will be thrown. It's Important
to always take error handling into account. A good example can be seen
at the [quickstart section](#quickstart), and further details can be read
via the [DescopeException class documentation](https://github.com/descope/descope-kotlin/blob/main/descopesdk/src/main/java/com/descope/types/Error.kt)

## Session Management

The `DescopeSessionManager` class is used to manage an authenticated
user session for an application.

The session manager takes care of loading and saving the session as well
as ensuring that it's refreshed when needed. For the default instances of
the `DescopeSessionManager` class this means using the Android Keystore
for secure storage of the session and refreshing it a short while before it expires.

Make sure you initialize Descope with your application context so that the
session manager implementation can access Android storage and load any
existing session and user data:

```kotlin
Descope.setup(applicationContext, projectId = "<PROJECT-ID>")
```

Once the user completes a sign in flow successfully you should set the
`DescopeSession` object as the active session of the session manager.

```kotlin
val authResponse = try {
    Descope.otp.verify(DeliverMethod.Email, "andy@example.com", "123456")
} catch (e: DescopeException) {
    // Handle errors here
}
val session = DescopeSession(authResponse)
Descope.sessionManager.manageSession(session)
```

The session manager can then be used at any time to ensure the session
is valid and to authenticate outgoing requests to your backend with a
bearer token authorization header.

```kotlin
val connection = url.openConnection() as HttpsURLConnection
connection.setAuthorization(Descope.sessionManager)
```

If your backend uses a different authorization mechanism you can of course
use the session JWT directly instead of the extension function. You can either
add another extension function on `URLRequest` such as the one above, or you
can do the following.

```kotlin
try {
    Descope.sessionManager.refreshSessionIfNeeded()
} catch (e: DescopeException) {
    // Handle errors here
}
Descope.sessionManager.session?.sessionJwt?.apply {
    connection.setRequestProperty("X-Auth-Token", this)
} ?: throw ServerError.unauthorized
```

When the application is relaunched the `DescopeSessionManager` loads any
existing session automatically, so you can check straight away if there's
an authenticated user.

```kotlin
// Application class onCreate
override fun onCreate() {
    super.onCreate()
    Descope.setup(this, projectId = "<Your-Project-Id>")
    Descope.sessionManager.session?.run {
        print("User is logged in: $this")
    }
}
```

When the user wants to sign out of the application we clear it 
from the session manager and revoke the active session:

```kotlin
Descope.sessionManager.clearSession()
Descope.sessionManager.session?.refreshJwt?.let { refreshJwt ->
    // revoke can be called without waiting for the response or 
    // any error handling since it's not a required measure
    // to log the user out
    myScope.launch(Dispatchers.Main) {
        try {
            Descope.auth.revokeSessions(RevokeType.CurrentSession, refreshJwt)
        } catch (ignored: Exception) {
        }
    }
}
```

It is also possible to revoke all sessions by providing the appropriate `RevokeType` parameter.

You can customize how the `DescopeSessionManager` stores the session by
using your own `storage` object. See the documentation for more details.

## Running Flows

We can authenticate users by building and running Flows. Flows are built in the Descope 
[flow editor](https://app.descope.com/flows). The editor allows you to easily
define both the behavior and the UI that take the user through their
authentication journey. Read more about it in the  Descope
[getting started](https://docs.descope.com/build/guides/gettingstarted/) guide.

### Setup #1: Define and host your flow

Before we can run a flow, it must first be defined and hosted. Every project
comes with predefined flows out of the box. You can customize your flows to suit your needs
and host it. Follow
the [getting started](https://docs.descope.com/build/guides/gettingstarted/) guide for more details.

### (OPTIONAL) Setup #2: Enable App Links for Magic Link and OAuth (social)

Some authentication methods rely on leaving the application's context to authenticate the
user, such as navigating to an identity provider's website to perform OAuth (social) authentication,
or receiving a Magic Link via email or text message. If you do not intend to use these authentication
methods, you can skip this step. Otherwise, in order for the user to get back
to your application, setting up [App Links](https://developer.android.com/training/app-links#android-app-links) is required.
Once you have a domain set up and [verified](https://developer.android.com/training/app-links/verify-android-applinks) for sending App Links,
you'll need to handle the incoming deep links in your app, and resume the flow:

#### Define an Activity to handle the App Link and resume a flow

Any activity can handle an incoming App Link, however in order to resume the flow, the `DescopeFlowView`
used to run the flow must be called with the `resumeFromDeepLink()` function.

_this code example demonstrates how app links can be handled - you're app architecture might differ'_
```kotlin
class FlowRedirectActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // assuming descopeFlowView is a reference to your instance of DescopeFlowView
        intent?.data?.run {
            descopeFlowView.resumeFromDeepLink(this)
        }
    }

    // alternatively you might receive the URI from another activity
    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        intent?.getStringExtra(descopeFlowUri)?.run {
            // assuming descopeFlowView is a reference to your instance of DescopeFlowView
            descopeFlowView.resumeFromDeepLink(Uri.parse(this))
        }
    }
}
```

#### Add a matching Manifest declaration
```xml
<activity
    android:name=".FlowRedirectActivity"
    android:exported="true">  <!-- exported required for app links -->
    <intent-filter android:autoVerify="true"> <!-- autoVerify required for app links -->
        <action android:name="android.intent.action.VIEW" />
        <category android:name="android.intent.category.DEFAULT" />
        <category android:name="android.intent.category.BROWSABLE" />

        <!-- replace with your host, the path can change must must be reflected when running the flow -->
        <data android:scheme="https" android:host="<YOUR_HOST_HERE>" android:path="/done" />
    </intent-filter>

    <!-- Optional: App Links are blocked by default on Opera and some other browsers. Add a custom scheme for that use case specifically -->
    <intent-filter>
        <action android:name="android.intent.action.VIEW" />
        <category android:name="android.intent.category.DEFAULT" />
        <category android:name="android.intent.category.BROWSABLE" />

        <!-- replace with something unique. this will only be used as a backup for Opera users. -->
        <data android:scheme="myapp" android:host="auth"  />
    </intent-filter>
</activity>
```

### Run a Flow

After completing the prerequisite steps, it is now possible to run a flow.
The flow will run in a dedicated `DescopeFlowView` which receives a `DescopeFlow`
object. The `DescopeFlow` objects defines all of the options available when running a flow.
Read the class documentation for a detailed explanation. The flow needs to reside in your UI in
some form, and to start it, call the `run()` function

```kotlin
descopeFlowView.listener = object : DescopeFlowView.Listener {
    override fun onReady() {
        // present the flow view via animation, or however you see fit
    }

    override fun onSuccess(response: AuthenticationResponse) {
        // optionally hide the flow UI

        // manage the incoming session
        Descope.sessionManager.manageSession(DescopeSession(response))

        // launch the "logged in" UI of your app
    }

    override fun onError(exception: DescopeException) {
        // handle any errors here
    }

    override fun onNavigation(uri: Uri): DescopeFlowView.NavigationStrategy {
        // manage navigation event by deciding whether to open the URI
        // in a custom tab (default behavior), inline, or do nothing.
    }
}

val descopeFlow = DescopeFlow("<URL_FOR_FLOW_IN_SETUP_#1>")
// If using Descope hosted flows, you can provide the flow ID to run
// val descopeFlow = DescopeFlow.hosted("<FLOW_ID_TO_RUN>")

// set the OAuth provider ID that is configured to "sign in with Google"
descopeFlow.oauthNativeProvider = OAuthProvider.Google
// set the oauth redirect URI to use your app's deep link 
descopeFlow.oauthRedirect = "<URL_FOR_APP_LINK_IN_SETUP_#2>"
// customize the flow presentation further
descopeFlow.presentation = flowPresentation
// run the flow
descopeFlowView.run(descopeFlow)
```

## Authentication Methods

We can authenticate users by using any combination of the authentication methods
supported by this SDK.
Here are some examples for how to authenticate users:

### OTP Authentication

Send a user a one-time password (OTP) using your preferred delivery
method (_email / SMS_). An email address or phone number must be
provided accordingly.

The user can either `sign up`, `sign in` or `sign up or in`

```kotlin
// Every user must have a loginId. All other user details are optional:
try {
    Descope.otp.signUp(
        DeliveryMethod.Email, "andy@example.com", SignUpDetails(
            name = "Andy Rhoads"
        )
    )
} catch (e: DescopeException) {
    // Handle errors here
}
```

The user will receive a code using the selected delivery method. Verify
that code using:

```kotlin
try {
    val authResponse = Descope.otp.verify(DeliveryMethod.Email, "andy@example.com", "123456")
} catch (e: DescopeException) {
    // Handle errors here
}
```

### Magic Link

Send a user a Magic Link using your preferred delivery method (_email / SMS_).
The Magic Link will redirect the user to page where the its token needs
to be verified. This redirection can be configured in code, or globally
in the [Descope Console](https://app.descope.com/settings/authentication/magiclink)

The user can either `sign up`, `sign in` or `sign up or in`

```kotlin
// If configured globally, the redirect URI is optional. If provided however, it will be used
// instead of any global configuration
try {
    Descope.magiclink.signUp(DeliveryMethod.Email, "andy@example.com")
} catch (e: DescopeException) {
    // Handle errors here
}
```

To verify a magic link, your redirect page must call the validation function
on the token (`t`) parameter (`https://your-redirect-address.com/verify?t=<token>`):

```kotlin
try {
    val authResponse = Descope.magiclink.verify("<token>")
} catch (e: DescopeException) {
    // Handle errors here
}
```

### Enchanted Link

Send a user an Enchanted Link over email. The email contains three links, and the
returned `linkId` tells the user which one to press. Use the `pendingRef` to poll
until they do.

```kotlin
try {
    val response = Descope.enchantedLink.signUpOrIn(DeliveryMethod.Email, "andy@example.com")
    val authResponse = Descope.enchantedLink.pollForSession(response.pendingRef)
} catch (e: DescopeException) {
    // Handle errors here
}
```

The enchanted link can also be delivered by SMS. The login ID is a phone number, and
the response carries `maskedPhone` instead of `maskedEmail`. Only the correct link is
sent in the text message, so the user has nothing to choose.

```kotlin
try {
    val response = Descope.enchantedLink.signUpOrIn(DeliveryMethod.Sms, "+15551234567")
    val authResponse = Descope.enchantedLink.pollForSession(response.pendingRef)
} catch (e: DescopeException) {
    // Handle errors here
}
```

`updatePhone` adds a phone number to an existing user, verified by an enchanted link
sent over SMS, using the `refreshJwt` of their active session.

### OAuth

Users can authenticate using their social logins, using the OAuth protocol.
Configure your OAuth settings on the [Descope console](https://app.descope.com/settings/authentication/social).

The simplest way is to call `web`, which opens the provider in a Custom Tab,
waits for the redirect back to the app, and exchanges the code:

```kotlin
try {
    // If configured globally, the redirect URL is optional
    val authResponse = Descope.oauth.web(activity, OAuthProvider.Github, redirectUrl = "<URL_FOR_APP_LINK>")
    val session = DescopeSession(authResponse)
    Descope.sessionManager.manageSession(session)
} catch (e: DescopeException) {
    if (e == DescopeException.customTabCancelled) {
        // The user closed the Custom Tab
    }
    // Handle other errors here
}
```

The redirect URL must open your app using a deep link. The manifest setup is the same
as in [Enable App Links](#optional-setup-2-enable-app-links-for-magic-link-and-oauth-social),
but the receiving Activity passes the incoming URI to `Descope.handleUri`:

```kotlin
class AuthRedirectActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent?.data?.let { Descope.handleUri(it) }
        finish()
    }
}
```

To manage the redirect yourself instead, start the OAuth redirect chain:

```kotlin
// Choose an oauth provider out of the supported providers
// If configured globally, the redirect URL is optional. If provided however, it will be used
// instead of any global configuration.
// Redirect the user to the returned URL to start the OAuth redirect chain
try {
    val authURL = Descope.oauth.signUpOrIn(OAuthProvider.Github, redirectUrl = "exampleauthschema://my-app.com/handle-oauth")
} catch (e: DescopeException) {
    // Handle errors here
}
```

Take the generated URL and authenticate the user using `Chrome Custom Tabs`
The user will authenticate with the authentication provider, and will be
redirected back to the redirect URL, with an appended `code` HTTP URL parameter.
Exchange it to validate the user:

```kotlin
// Catch the redirect using a dedicated deep link Activity
override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val incomingUri: Uri = intent?.data ?: return
    val code = incomingUri.getQueryParameter("code")

    // could be any scope that makes sense in your application
    GlobalScope.launch {
        try {
            // Exchange code for session
            val authResponse = Descope.oauth.exchange(code)
            val session = DescopeSession(authResponse)
            Descope.sessionManager.manageSession(session)
        } catch (e: DescopeException) {
            // Handle errors here
        }
    }
}
```

### SSO/SAML

Users can authenticate to a specific tenant using SAML or Single Sign On.
Configure your SSO/SAML settings on the [Descope console](https://app.descope.com/settings/authentication/sso).

The simplest way is to call `web`, which works the same as `Descope.oauth.web`
and requires the same deep link setup:

```kotlin
try {
    // If configured globally, the redirect URL is optional
    val authResponse = Descope.sso.web(activity, emailOrTenantId = "my-tenant-ID", redirectUrl = "<URL_FOR_APP_LINK>")
    val session = DescopeSession(authResponse)
    Descope.sessionManager.manageSession(session)
} catch (e: DescopeException) {
    // Handle errors here
}
```

To manage the redirect yourself instead, start the SSO/SAML redirect chain:

```kotlin
// Choose which tenant to log into
// If configured globally, the return URL is optional. If provided however, it will be used
// instead of any global configuration.
// Redirect the user to the returned URL to start the SSO/SAML redirect chain
val authURL = Descope.sso.start(emailOrTenantId = "my-tenant-ID", redirectUrl = "exampleauthschema://my-app.com/handle-saml")
```

Take the generated URL and authenticate the user using `Chrome Custom Tabs`
The user will authenticate with the authentication provider, and will be
redirected back to the redirect URL, with an appended `code` HTTP URL parameter.
Exchange it to validate the user:

```kotlin
// Catch the redirect using a dedicated deep link Activity
override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val incomingUri: Uri = intent?.data ?: return
    val code = incomingUri.getQueryParameter("code")

    // could be any scope that makes sense in your application
    GlobalScope.launch {
        try {
            // Exchange code for session
            val authResponse = Descope.sso.exchange(code)
            val session = DescopeSession(authResponse)
            Descope.sessionManager.manageSession(session)
        } catch (e: DescopeException) {
            // Handle errors here
        }
    }
}
```

### Passkeys

Users can authenticate by creating or using a [passkey](https://fidoalliance.org/passkeys/).
Configure your Passkey/WebAuthn settings on the [Descope console](https://app.descope.com/settings/authentication/webauthn).
Make sure it is enabled and that the top level domain is configured correctly.
After that, go through the [Add support for Digital Asset Links](https://developer.android.com/identity/credential-manager/prerequisites)
setup, as described in the official Google docs, and complete the asset links and manifest preparations.

**Note:** The passkey operations are all suspending functions that perform
network requests before and after displaying the modal authentication view.
It is thus recommended to switch the user interface to a loading state before
calling them, otherwise the user might accidentally interact with the app when
the authentication view is not being displayed.

```kotlin
// Enter loading state...

try {
    val authResponse = Descope.passkey.signUpOrIn(this@MyActivity, loginId)
    val session = DescopeSession(authResponse)
    Descope.sessionManager.manageSession(session)
} catch (e: DescopeException) {
    // Handle errors here
}

// Exit loading state...
```

### Restore Credentials

Users can stay signed in when they move to a new device, using Android's [Restore Credentials](https://developer.android.com/identity/sign-in/restore-credentials).
Enable restore credentials in the Descope console, and add your app's signing certificate fingerprints there.
If you use Play App Signing make sure to add the fingerprint of the app signing key rather than the upload key.
Restore credentials require Android 9 (API 28) or later and Google Play services.

In most circumstances it's recommended to let the session manager take care of registering
restore credentials after the user signs in:

```kotlin
Descope.setup(this, projectId = "<Your-Project-Id>") {
    autoRegisterRestoreCredentials = true
}
```

When the application is launched and there's no active session, try to restore it before
showing the login screen.

**Note:** Restoring a session performs network requests, so make sure to switch the user
interface to a loading state before calling `restore`.

```kotlin
if (Descope.sessionManager.session == null) {
    // Enter loading state...

    val authResponse = try {
        Descope.restoreCredentials.restore(context)
    } catch (e: DescopeException) {
        // Handle errors here
        null
    }
    if (authResponse != null) {
        Descope.sessionManager.manageSession(DescopeSession(authResponse))
    }

    // Exit loading state...
}
```

When the user wants to sign out of the application we also clear the restore credentials,
otherwise they might be signed in again on the next launch:

```kotlin
Descope.sessionManager.clearSession()
try {
    Descope.restoreCredentials.clear(context)
} catch (e: DescopeException) {
    // Handle errors here
}
```

If you don't use the default session manager, or if only some users should have restore credentials,
you can call `register` directly instead. It's best to do this right after the user signs in
or after the session is refreshed, but never while it's being refreshed. The returned tokens
replace the ones in the session, so make sure to update it before using it again:

```kotlin
if (!session.hasRestoreCredentials) {
    try {
        val refreshResponse = Descope.restoreCredentials.register(context, session.refreshJwt)
        Descope.sessionManager.updateTokens(refreshResponse)
    } catch (e: DescopeException) {
        // Handle errors here
    }
}
```

The refresh token is replaced when restore credentials are registered, so always read it
from the active session rather than keeping a copy of it.

### Digital Wallets

Users can sign in with an ID they keep in a digital wallet, such as a mobile driver's license, after they enroll it while signed in.
Configure your wallet settings on the [Descope console](https://app.descope.com/settings/authentication/wallet), and add your app's signing certificate fingerprints to them.
Wallet requests need Android 9 (API 28) or later and a recent version of Google Play services, which you can check with `Descope.wallet.isSupported`.

**Note:** The wallet operations are all suspending functions that perform
network requests before and after displaying the wallet view.
It is thus recommended to switch the user interface to a loading state before
calling them, otherwise the user might accidentally interact with the app when
the wallet view is not being displayed.

```kotlin
// Enroll an ID for a signed in user
val document = Descope.wallet.enroll(this@MyActivity, refreshJwt = session.refreshJwt)

// Later on, sign in with the enrolled ID
try {
    val authResponse = Descope.wallet.signIn(this@MyActivity, loginId)
    val session = DescopeSession(authResponse)
    Descope.sessionManager.manageSession(session)
} catch (e: DescopeException) {
    // Handle errors here
}
```

To verify an ID without signing in, request the claims you need.
The returned claims aren't signed, so your backend shouldn't accept them from the app as proof.

```kotlin
val claims = listOf(DescopeWalletClaim(listOf("org.iso.18013.5.1", "age_over_18")))
val document = Descope.wallet.verify(this@MyActivity, claims)
val isAdult = (document.claims["org.iso.18013.5.1"] as? Map<*, *>)?.get("age_over_18") == true
```

### TOTP Authentication

The user can authenticate using an authenticator app, such as Google Authenticator.
Sign up like you would using any other authentication method. The sign up response
will then contain a QR code `image` that can be displayed to the user to scan using
their mobile device camera app, or the user can enter the `key` manually or click
on the link provided by the `provisioningURL`.

Existing users can add TOTP using the `update` function.

```kotlin
try {
    // Every user must have a loginId. All other user information is optional
    val totpResponse = Descope.totp.signUp(loginId = "andy@example.com")

    // Use one of the provided options to have the user add their credentials to the authenticator
    // totpResponse.provisioningURL
    // totpResponse.image
    // totpResponse.key
} catch (e: DescopeException) {
    // Handle errors here
}
```

There are 3 different ways to allow the user to save their credentials in their
authenticator app - either by clicking the provisioning URL, scanning the QR
image or inserting the key manually. After that, signing in is done using the
code the app produces.

```kotlin
try {
    val authResponse = Descope.totp.verify(loginId = "andy@example.com", code = "987654")
} catch (e: DescopeException) {
    // Handle errors here
}
```

### Password Authentication

Authenticate users using a password.

#### Sign Up with Password

To create a new user that can later sign in with a password:

```kotlin
try {
    val authResponse = Descope.password.signUp(
        "andy@example.com",
        "securePassword123!",
        SignUpDetails(
            name = "Andy Rhoads"
        )
    )
} catch (e: DescopeException) {
    // Handle errors here
}
```

#### Sign In with Password

Authenticate an existing user using a password:

```kotlin
try {
    val authResponse = Descope.password.signIn(
        "andy@example.com",
        "securePassword123!"
    )
} catch (e: DescopeException) {
    // Handle errors here
}
```

#### Update Password

If you need to update a user's password:

```kotlin
try {
    Descope.password.update(
        "andy@example.com",
        "newSecurePassword456!",
        "user-refresh-jwt"
    )
} catch (e: DescopeException) {
    // Handle errors here
}
```

#### Replace Password

To replace a user's password by providing their current password:

```kotlin
try {
    val authResponse = Descope.password.replace(
        "andy@example.com",
        "securePassword123!",
        "newSecurePassword456!"
    )
} catch (e: DescopeException) {
    // Handle errors here
}
```

#### Send Password Reset Email

Initiate a password reset by sending an email:

```kotlin
try {
    Descope.password.sendReset(
        "andy@example.com",
        "exampleauthschema://my-app.com/handle-reset"
    )
} catch (e: DescopeException) {
    // Handle errors here
}
```

## Additional Information

To learn more please see the [Descope Documentation and API reference page](https://docs.descope.com/).

## Contact Us

If you need help you can email [Descope Support](mailto:support@descope.com)

## License

The Descope SDK for Android is licensed for use under the terms and conditions
of the [MIT license Agreement](https://github.com/descope/descope-android/blob/main/LICENSE).
