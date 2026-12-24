package com.descope.android

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.net.toUri
import com.descope.internal.http.REFRESH_COOKIE_NAME
import com.descope.internal.http.SESSION_COOKIE_NAME
import com.descope.internal.http.failureFromResponseCode
import com.descope.internal.others.debug
import com.descope.internal.others.error
import com.descope.internal.others.info
import com.descope.internal.others.isUnsafeEnabled
import com.descope.internal.others.parseServerError
import com.descope.internal.others.stringOrEmptyAsNull
import com.descope.internal.others.with
import com.descope.internal.routes.isWalletSupported
import com.descope.internal.routes.isWebAuthnSupported
import com.descope.sdk.DescopeLogger
import com.descope.sdk.DescopeSdk
import com.descope.types.DescopeException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.lang.ref.WeakReference
import java.util.UUID

private const val retryWindow = 10 * 1000L
private const val retryInterval = 1250L

// Bridge

@SuppressLint("SetJavaScriptEnabled")
internal class FlowBridge(val webView: WebView) {

    interface Listener {
        fun onLoaded()
        fun onFound()
        fun onReady(tag: String)
        fun onRequest(request: FlowBridgeRequest)
        fun onNavigation(uri: Uri): Boolean
        fun onSuccess(data: String?, url: String)
        fun onError(error: DescopeException)
    }

    var flow: DescopeFlow? = null
    var listener: Listener? = null
    var logger: DescopeLogger? = null
    var attributes = FlowBridgeAttributes()

    private val handler = Handler(Looper.getMainLooper())
    private val retryRunnable = createRetryRunnable(WeakReference(this))
    private var alreadySetUp = false
    private var alreadyFound = false
    private var startedAt = 0L
    private var attempts = 0

    @Volatile
    private var secret = UUID.randomUUID().toString()
    private var origin: String? = null

    // JavaScript Interface

    private val javascriptInterface = object {
        @JavascriptInterface fun onFound(secret: String?, origin: String, data: String) = verify(secret) { bridgeOnFound(origin, data) }
        @JavascriptInterface fun onReady(secret: String?, tag: String) = verify(secret) { bridgeOnReady(tag) }
        @JavascriptInterface fun onSuccess(secret: String?, data: String?, url: String) = verify(secret) { bridgeOnSuccess(data, url) }
        @JavascriptInterface fun onAbort(secret: String?, reason: String) = verify(secret) { bridgeOnAbort(reason) }
        @JavascriptInterface fun onError(secret: String?, error: String) = verify(secret) { bridgeOnError(error) }
        @JavascriptInterface fun native(secret: String?, response: String?) = verify(secret) { bridgeOnNative(response) }
        @JavascriptInterface fun onLog(secret: String?, tag: String, message: String) = verify(secret) { bridgeOnLog(tag, message) }
    }

    // The interface above is exposed to every frame in every page, but only the flow page is given the secret
    private fun verify(value: String?, block: () -> Unit) {
        if (value != secret) {
            logger.info("Bridge ignored message from untrusted webpage")
            return
        }
        block()
    }

    private fun bridgeOnFound(origin: String, data: String) {
        logger.info("Received found event")
        val json = JSONObject(data)
        handler.post {
            this.origin = origin
            attributes.refreshCookieName = json.stringOrEmptyAsNull("refreshCookieName")
            alreadyFound = true
            listener?.onFound()
        }
    }

    private fun bridgeOnReady(tag: String) {
        handler.post {
            listener?.onReady(tag)
        }
    }

    private fun bridgeOnSuccess(data: String?, url: String) {
        handler.post {
            listener?.onSuccess(data, url)
        }
    }

    private fun bridgeOnAbort(reason: String) {
        val error = if (reason.isNotEmpty()) {
            logger.error("Flow aborted with a failure reason", reason)
            DescopeException.flowFailed.with(message = reason)
        } else {
            logger.info("Flow aborted with cancellation")
            DescopeException.flowCancelled
        }
        handler.post {
            listener?.onError(error)
        }
    }

    private fun bridgeOnError(error: String) {
        val parsed = parseServerError(error)
        val exception = when {
            parsed == null -> DescopeException.flowFailed.with(message = error)
            // Convert server flow cancellation to local flow cancellation for cohesive error handling
            parsed.code == "E102122" -> DescopeException.flowCancelled.with(message = parsed.message, traceId = parsed.traceId)
            else -> parsed
        }
        handler.post {
            listener?.onError(exception)
        }
    }

    private fun bridgeOnNative(response: String?) {
        if (response == null) {
            logger.info("Skipping bridge call because response is null")
            return
        }
        handler.post {
            try {
                val request = FlowBridgeRequest.fromJson(response)
                listener?.onRequest(request)
            } catch (e: DescopeException) {
                listener?.onError(e)
            }
        }
    }

    private fun bridgeOnLog(tag: String, message: String) {
        if (tag == "fail") {
            logger.error("Bridge encountered script error in webpage", message)
        } else if (logger.isUnsafeEnabled && !message.contains("Fetched theme")) {
            val logMessage = "Webview console.$tag: $message"
            when (tag) {
                "error" -> logger.error(logMessage)
                "warn", "info", "log" -> logger.info(logMessage)
                else -> logger.debug(logMessage)
            }
        }
    }

    // Chrome Client

    private val chromeClient = object : WebChromeClient() {
        override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
            val message = consoleMessage?.message() ?: return false
            return handleConsoleMessage(message, consoleMessage.messageLevel())
        }
    }

    private fun handleConsoleMessage(message: String, level: ConsoleMessage.MessageLevel): Boolean {
        if (level == ConsoleMessage.MessageLevel.ERROR) {
            logger?.error("WebView console.error", message)
        }
        return true
    }

    // View Client

    private val viewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
            val uri = request?.url ?: return false
            if (request.isRedirect) return false
            return handleUrlLoading(uri)
        }
        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) = handlePageStarted(url)
        override fun onPageFinished(view: WebView?, url: String?) = handlePageFinished(url)
        override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
            if (request?.isForMainFrame == true) handleReceivedError(error?.errorCode ?: 0, error?.description?.toString())
        }
        override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest?, errorResponse: WebResourceResponse?) {
            if (request?.isForMainFrame == true) handleReceivedHttpError(errorResponse?.statusCode ?: 0)
        }
    }

    private fun handleUrlLoading(uri: Uri): Boolean {
        logger.info("Flow attempting to navigate to a URL", uri)
        return listener?.onNavigation(uri) ?: true
    }

    private fun handlePageStarted(url: String?) {
        logger.info("On page started", url)
        if (alreadySetUp) {
            logger.error("Bridge is already set up", url, webView.progress)
            return
        }
        alreadySetUp = true

        webView.evaluateJavascript(makeLoggingScript(secret), {})

        val setupScript = makeSetupScript(DescopeSystemInfo.getInstance(webView.context), isWalletSupported(webView.context), secret)
        webView.evaluateJavascript(setupScript, {})

        listener?.onLoaded()
    }

    private fun handlePageFinished(url: String?) {
        logger.info("On page finished", url, webView.progress)
    }

    private fun handleReceivedError(errorCode: Int, description: String?) {
        logger.error("Error loading flow page", errorCode, description)
        if (scheduleRetryAfterError()) return
        val failure = description ?: ""
        val message = when (errorCode) {
            WebViewClient.ERROR_HOST_LOOKUP -> if ("INTERNET_DISCONNECTED" in failure) "The Internet connection appears to be offline" else "The server could not be found"
            WebViewClient.ERROR_CONNECT -> "Failed to connect to the server"
            WebViewClient.ERROR_TIMEOUT -> "The connection timed out"
            else -> "The URL failed to load${if (failure.isBlank()) "" else " ($failure)"}"
        }
        val exception = DescopeException.networkError.with(message = message)
        listener?.onError(exception)
    }

    private fun handleReceivedHttpError(statusCode: Int) {
        logger.error("Flow page failed to load", statusCode)
        if (statusCode >= 500 && scheduleRetryAfterError()) return
        val message = failureFromResponseCode(statusCode)
        val exception = DescopeException.networkError.with(message = message)
        listener?.onError(exception)
    }

    private fun scheduleRetryAfterError(): Boolean {
        handler.removeCallbacks(retryRunnable) // the same load can fail more than once
        val retryIn = attempts * retryInterval
        if (alreadyFound || System.currentTimeMillis() - startedAt + retryIn > retryWindow) {
            return false
        }

        logger.info("Will retry to load in $retryIn ms")
        handler.postDelayed(retryRunnable, retryIn)
        return true
    }

    // Init

    init {
        webView.settings.javaScriptEnabled = true
        webView.settings.javaScriptCanOpenWindowsAutomatically = true
        webView.settings.domStorageEnabled = true
        webView.addJavascriptInterface(javascriptInterface, "flow")
        webView.webChromeClient = chromeClient
        webView.webViewClient = viewClient
    }

    // Lifecycle

    fun start() {
        val url = flow?.url ?: return
        alreadySetUp = false
        secret = UUID.randomUUID().toString()
        origin = null
        startedAt = System.currentTimeMillis()
        attempts = 1
        alreadyFound = false
        handler.removeCallbacks(retryRunnable)
        load(url)
    }

    fun reload() {
        val url = flow?.url ?: return
        if (alreadyFound) return // the flow was found despite the error
        alreadySetUp = false // the bridge might have been set up in an error page
        attempts++
        logger.info("Retrying to load flow (attempt $attempts)")
        load(url)
    }

    private fun load(url: String) {
        val hasFragment = url.contains("#")
        val isCurrentUrl = webView.url?.normalizedUrl() == url.normalizedUrl()
        if (hasFragment && isCurrentUrl) {
            // calling loadUrl here would only scroll the page to the fragment
            webView.reload()
        } else {
            webView.loadUrl(url)
        }
    }

    // Bridge API

    fun initialize(nativeOptions: String, refreshJwt: String, sessionJwt: String, clientInputs: String) {
        call("initialize", nativeOptions, refreshJwt, sessionJwt, clientInputs)
    }

    fun updateRefreshJwt(refreshJwt: String) {
        call("updateRefreshJwt", refreshJwt)
    }

    fun updateSessionJwt(sessionJwt: String) {
        call("updateSessionJwt", sessionJwt)
    }

    fun postResponse(response: FlowBridgeResponse) {
        call("handleResponse", response.typeName, response.payload)
    }

    // Public Utilities

    fun runJavaScript(code: String) {
        webView.evaluateJavascript(code.javaScriptAnonymousFunction(), {})
    }

    fun addStyles(css: String) {
        runJavaScript(
            """
const styles = ${css.javaScriptLiteralString()}
const element = document.createElement('style')
element.textContent = styles
document.head.appendChild(element)
"""
        )
    }

    // Private

    private fun call(function: String, vararg params: String) {
        val escaped = params.joinToString(", ") { it.javaScriptLiteralString() }
        // the flow page might have been replaced, webpages can't override window.location
        val javascript = """
            if (window.location.origin === ${origin.javaScriptLiteralString()}) {
                window.descopeBridge.internal.$function($escaped)
            }
        """
        webView.evaluateJavascript(javascript, {})
    }
}

// Supporting Types

internal data class FlowBridgeAttributes(
    var refreshCookieName: String? = null,
)

internal sealed class FlowBridgeRequest {
    class OAuthNative(val start: JSONObject) : FlowBridgeRequest()
    class WebAuth(val variant: String, val startUrl: String) : FlowBridgeRequest()
    class WebAuthnCreate(val transactionId: String, val options: String) : FlowBridgeRequest()
    class WebAuthnGet(val transactionId: String, val options: String) : FlowBridgeRequest()
    class WalletGet(val transactionId: String, val requests: JSONArray) : FlowBridgeRequest()
    class Unsupported(val name: String) : FlowBridgeRequest()

    val type
        get() = when (this) {
            is OAuthNative -> "oauthNative"
            is WebAuth -> variant
            is WebAuthnCreate -> "webauthnCreate"
            is WebAuthnGet -> "webauthnGet"
            is WalletGet -> "walletGet"
            is Unsupported -> name
        }

    companion object {
        fun fromJson(jsonString: String): FlowBridgeRequest = try {
            parse(JSONObject(jsonString))
        } catch (e: JSONException) {
            throw DescopeException.flowFailed.with(message = "Invalid JSON data in flow native event", cause = e)
        }

        private fun parse(json: JSONObject): FlowBridgeRequest {
            val type = json.getString("type")
            return (json.optJSONObject("payload") ?: JSONObject()).run {
                when (type) {
                    "oauthNative" -> OAuthNative(start = getJSONObject("start"))
                    "oauthWeb", "sso", "externalAuth" -> WebAuth(variant = type, startUrl = getString("startUrl"))
                    "webauthnCreate" -> WebAuthnCreate(transactionId = getString("transactionId"), options = getString("options"))
                    "webauthnGet" -> WebAuthnGet(transactionId = getString("transactionId"), options = getString("options"))
                    "walletGet" -> WalletGet(transactionId = getString("transactionId"), requests = getJSONArray("requests"))
                    else -> Unsupported(name = type)
                }
            }
        }
    }
}

internal sealed class FlowBridgeResponse {
    class OAuthNative(val stateId: String, val identityToken: String) : FlowBridgeResponse()
    class WebAuthn(val type: String, val transactionId: String, val response: String) : FlowBridgeResponse()
    class DeepLink(val type: String, val url: String) : FlowBridgeResponse()
    class Wallet(val transactionId: String, val protocol: String, val response: String) : FlowBridgeResponse()
    class Failure(val failure: String, val failureReason: String? = null, val failureMessage: String? = null) : FlowBridgeResponse()

    val typeName: String
        get() = when (this) {
            is OAuthNative -> "oauthNative"
            is WebAuthn -> type
            is DeepLink -> type
            is Wallet -> "walletGet"
            is Failure -> "failure"
        }

    val payload: String
        get() = when (this) {
            is OAuthNative -> JSONObject().apply {
                put("nativeOAuth", JSONObject().apply {
                    put("stateId", stateId)
                    put("idToken", identityToken)
                })
            }.toString()
            is WebAuthn -> JSONObject().apply {
                put("transactionId", transactionId)
                put("response", response)
            }.toString()
            is DeepLink -> JSONObject().apply { put("url", url) }.toString()
            is Wallet -> JSONObject().apply {
                put("transactionId", transactionId)
                put("walletProtocol", protocol)
                put("response", response)
            }.toString()
            is Failure -> JSONObject().apply {
                put("failure", failure)
                failureReason?.let { put("failureReason", it) }
                failureMessage?.let { put("failureMessage", it) }
            }.toString()
        }
}


// Retry

private fun createRetryRunnable(ref: WeakReference<FlowBridge>) = Runnable {
    val bridge = ref.get() ?: return@Runnable
    bridge.reload()
}

// URL

// The webview reports its URL with a lowercase host and a non-empty path
private fun String.normalizedUrl(): Uri {
    val uri = toUri()
    val builder = uri.buildUpon()
    builder.scheme(uri.scheme?.lowercase())
    builder.encodedAuthority(uri.encodedAuthority?.lowercase())
    if (uri.encodedPath.isNullOrEmpty()) {
        builder.encodedPath("/")
    }
    return builder.build()
}

// JavaScript

private fun String?.javaScriptLiteralString() = if (this == null) "''"
    else "`" + replace("\\", "\\\\")
        .replace("$", "\\$")
        .replace("`", "\\`") + "`"

private fun String.javaScriptAnonymousFunction() = """
    (function() {
        $this
    })()
"""

private fun makeLoggingScript(secret: String) = """
(function() {
    const secret = ${secret.javaScriptLiteralString()}
    function stringify(args) {
        return Array.from(args).map(arg => {
            if (!arg) return ""
            if (typeof arg === 'string') return arg
            return JSON.stringify(arg)
        }).join(' ')
    }
    window.onerror = function() { flow.onLog(secret, 'fail', stringify(arguments)); return true; };
    window.console.error = function() { flow.onLog(secret, 'error', stringify(arguments)); };
    window.console.warn = function() { flow.onLog(secret, 'warn', stringify(arguments)); };
    window.console.info = function() { flow.onLog(secret, 'info', stringify(arguments)); };
    window.console.debug = function() { flow.onLog(secret, 'debug', stringify(arguments)); };
    window.console.log = function() { flow.onLog(secret, 'log', stringify(arguments)); };
})();
"""

private fun makeSetupScript(systemInfo: SystemInfo, walletSupported: Boolean, secret: String) = """

window.descopeBridge = {
    hostInfo: {
        sdkName: 'android',
        sdkVersion: ${DescopeSdk.VERSION.javaScriptLiteralString()},
        platformName: 'android',
        platformVersion: ${systemInfo.platformVersion.javaScriptLiteralString()},
        appName: ${systemInfo.appName.javaScriptLiteralString()},
        appVersion: ${systemInfo.appVersion.javaScriptLiteralString()},
        device: ${systemInfo.device.javaScriptLiteralString()},
        webauthn: $isWebAuthnSupported,
        wallet: $walletSupported,
    },

    abortFlow(reason) {
        this.internal.aborted = true
        flow.onAbort(this.internal.secret, typeof reason == 'string' ? reason : '')
    },

    startFlow() {
        this.internal.start()
    },

    internal: {
        secret: ${secret.javaScriptLiteralString()},

        component: null,

        aborted: false,

        start() {
            if (this.aborted || this.connect()) {
                return
            }

            console.debug('Waiting for Descope component')

            let interval
            interval = setInterval(() => {
                if (this.aborted || this.connect()) {
                    clearInterval(interval)
                }
            }, 20)
        },

        connect() {
            this.component ||= document.querySelector('descope-wc')
            if (!this.component) {
                return false
            }

            const attributes = {
                refreshCookieName: this.component.refreshCookieName || null,
            }

            flow.onFound(this.secret, window.location.origin, JSON.stringify(attributes))
            return true
        },

        initialize(nativeOptions, refreshJwt, sessionJwt, clientInputs) {
            // update webpage sdk headers and print sdk type and version to native log
            this.updateConfigHeaders()

            this.component.nativeOptions = JSON.parse(nativeOptions)
            this.updateRefreshJwt(refreshJwt)
            this.updateSessionJwt(sessionJwt)
            this.updateClientInputs(clientInputs)

            if (this.component.flowStatus === 'error') {
                flow.onError(this.secret, 'The flow failed during initialization')
            } else if (this.component.flowStatus === 'ready' || this.component.shadowRoot?.querySelector('descope-container')) {
                this.postReady('immediate') // can only happen in old web-components without lazy init
            } else {
                this.component.addEventListener('ready', () => {
                    this.postReady('listener')
                })
            }

            this.component.addEventListener('bridge', (event) => {
                flow.native(this.secret, JSON.stringify(event.detail))
            })

            this.component.addEventListener('error', (event) => {
                flow.onError(this.secret, JSON.stringify(event.detail))
            })

            this.component.addEventListener('success', (event) => {
                const response = (event.detail && Object.keys(event.detail).length) ? JSON.stringify(event.detail) : null
                flow.onSuccess(this.secret, response, window.location.href)
            })

            // ensure we support old web-components without this function
            this.component.lazyInit?.()

            return true
        },

        postReady(tag) {
            if (!this.component.bridgeVersion) {
                flow.onError(this.secret, 'The flow is using an unsupported web component version')
                return
            }
            this.disableTouchInteractions()
            flow.onReady(this.secret, tag)
        },

        updateConfigHeaders() {
            const config = window.customElements?.get('descope-wc')?.sdkConfigOverrides || {}

            const headers = config?.baseHeaders || {}
            console.debug(`Descope ${"$"}{headers['x-descope-sdk-name'] || 'unknown'} package version "${"$"}{headers['x-descope-sdk-version'] || 'unknown'}"`)

            const hostInfo = window.descopeBridge.hostInfo
            headers['x-descope-bridge-name'] = hostInfo.sdkName
            headers['x-descope-bridge-version'] = hostInfo.sdkVersion
            headers['x-descope-platform-name'] = hostInfo.platformName
            headers['x-descope-platform-version'] = hostInfo.platformVersion
            if (hostInfo.appName) {
                headers['x-descope-app-name'] = hostInfo.appName
            }
            if (hostInfo.appVersion) {
                headers['x-descope-app-version'] = hostInfo.appVersion
            }
            if (hostInfo.device) {
                headers['x-descope-device'] = hostInfo.device
            }
        },

        disableTouchInteractions() {
            const stylesheet = document.createElement("style")
            stylesheet.textContent = `
                * {
                    user-select: none;
                }
            `
            document.head.appendChild(stylesheet)

            this.component.injectStyle?.(`
                #content-root * {
                    user-select: none;
                }
            `)

            this.component.shadowRoot?.querySelectorAll('descope-enriched-text').forEach(t => {
                t.shadowRoot?.querySelectorAll('a').forEach(a => {
                    a.draggable = false
                })
            })

            this.component.shadowRoot?.querySelectorAll('img').forEach(a => {
                a.draggable = false
            })
        },

        updateRefreshJwt(refreshJwt) {
            if (refreshJwt) {
                const storagePrefix = this.component.storagePrefix || ''
                const storageKey = storagePrefix + ${REFRESH_COOKIE_NAME.javaScriptLiteralString()}
                window.localStorage.setItem(storageKey, refreshJwt)
            }
        },

        updateSessionJwt(sessionJwt) {
            const storagePrefix = this.component.storagePrefix || ''
            const storageKey = storagePrefix + ${SESSION_COOKIE_NAME.javaScriptLiteralString()}
            if (sessionJwt && this.component.getAttribute('send-session-token') === 'true') {
                window.localStorage.setItem(storageKey, sessionJwt)
            } else {
                window.localStorage.removeItem(storageKey)
            }
        },

        updateClientInputs(inputs) {
            let client = {}
            try {
                client = JSON.parse(this.component.getAttribute('client') || '{}')
            } catch (e) {}
            client = {
                ...client,
                ...JSON.parse(inputs || '{}'),
            }
            this.component.setAttribute('client', JSON.stringify(client))
        },

        handleResponse(type, payload) {
            this.component.nativeResume(type, payload)
        },
    }
}

window.descopeBridge.startFlow()

"""
