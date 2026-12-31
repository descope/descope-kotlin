package com.descope.internal.http

import com.descope.internal.others.optionalMap
import com.descope.internal.others.secToMs
import com.descope.internal.others.stringOrEmptyAsNull
import com.descope.internal.others.toBooleanMap
import com.descope.internal.others.toObjectList
import com.descope.internal.others.toStringList
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpCookie

internal const val SESSION_COOKIE_NAME = "DS"
internal const val REFRESH_COOKIE_NAME = "DSR"

internal data class JwtServerResponse(
    var sessionJwt: String?,
    var refreshJwt: String?,
    val user: UserResponse?,
    val firstSeen: Boolean,
    val cookieDomain: String,
    val cookiePath: String,
    val cookieName: String?,
    val sessionCookieName: String?,
    val externalToken: String?,
    val flowOutput: Map<String, Any>,
    val externalPasskey: Boolean,
) {
    companion object {
        fun fromJson(json: String, cookies: List<HttpCookie>) = JSONObject(json).run {
            val cookieName = stringOrEmptyAsNull("cookieName")
            val sessionCookieName = stringOrEmptyAsNull("sessionCookieName")

            var sessionJwt: String? = null
            var refreshJwt: String? = null

            // check cookies for tokens
            val effectiveSessionCookieName = sessionCookieName ?: SESSION_COOKIE_NAME
            val effectiveRefreshCookieName = cookieName ?: REFRESH_COOKIE_NAME
            cookies.forEach {
                when (it.name) {
                    effectiveSessionCookieName -> sessionJwt = it.value
                    effectiveRefreshCookieName -> refreshJwt = it.value
                }
            }

            JwtServerResponse(
                sessionJwt = stringOrEmptyAsNull("sessionJwt") ?: sessionJwt,
                refreshJwt = stringOrEmptyAsNull("refreshJwt") ?: refreshJwt,
                user = optJSONObject("user")?.run { UserResponse.fromJson(this) },
                firstSeen = optBoolean("firstSeen"),
                cookieDomain = stringOrEmptyAsNull("cookieDomain") ?: "",
                cookiePath = stringOrEmptyAsNull("cookiePath") ?: "",
                cookieName = cookieName,
                sessionCookieName = sessionCookieName,
                externalToken = stringOrEmptyAsNull("externalToken"),
                flowOutput = optionalMap("flowOutput"),
                externalPasskey = optBoolean("externalPasskey"),
            )
        }
    }
}

internal data class UserResponse(
    val userId: String,
    val loginIds: List<String>,
    val name: String?,
    val picture: String?,
    val email: String?,
    val verifiedEmail: Boolean,
    val phone: String?,
    val verifiedPhone: Boolean,
    val createdTime: Long,
    val customAttributes: Map<String, Any>,
    val givenName: String?,
    val middleName: String?,
    val familyName: String?,
    val password: Boolean,
    val status: String,
    val roleNames: List<String>,
    val ssoAppIds: List<String>,
    val oauthProviders: Map<String, Boolean>,
    val webauthn: Boolean,
    val totp: Boolean,
    val saml: Boolean,
    val scim: Boolean,
) {
    companion object {
        fun fromJson(json: String, cookies: List<HttpCookie>) = fromJson(JSONObject(json))

        fun fromJson(json: JSONObject) = json.run {
            UserResponse(
                userId = getString("userId"),
                loginIds = getJSONArray("loginIds").toStringList(),
                name = stringOrEmptyAsNull("name"),
                picture = stringOrEmptyAsNull("picture"),
                email = stringOrEmptyAsNull("email"),
                verifiedEmail = optBoolean("verifiedEmail"),
                phone = stringOrEmptyAsNull("phone"),
                verifiedPhone = optBoolean("verifiedPhone"),
                createdTime = getLong("createdTime").secToMs(),
                customAttributes = optionalMap("customAttributes"),
                givenName = stringOrEmptyAsNull("givenName"),
                middleName = stringOrEmptyAsNull("middleName"),
                familyName = stringOrEmptyAsNull("familyName"),
                password = optBoolean("password"),
                status = getString("status"),
                roleNames = getJSONArray("roleNames").toStringList(),
                ssoAppIds = getJSONArray("ssoAppIds").toStringList(),
                oauthProviders = getJSONObject("OAuth").toBooleanMap(),
                webauthn = optBoolean("webauthn"),
                totp = optBoolean("TOTP"),
                saml = optBoolean("SAML"),
                scim = optBoolean("SCIM"),
            )
        }
    }
}

internal data class TenantsResponse(
    val tenants: List<Tenant>,
) {

    data class Tenant(
        val tenantId: String,
        val name: String,
        val customAttributes: Map<String, Any>,
    )

    companion object {
        fun fromJson(json: String, cookies: List<HttpCookie>) = JSONObject(json).run {
            TenantsResponse(tenants = getJSONArray("tenants").toObjectList().map {
                Tenant(
                    tenantId = it.getString("id"),
                    name = it.getString("name"),
                    customAttributes = it.optionalMap("customAttributes"),
                )
            })
        }
    }
}

internal data class MaskedAddressServerResponse(
    val maskedEmail: String? = null,
    val maskedPhone: String? = null,
) {
    companion object {
        fun fromJson(json: String, cookies: List<HttpCookie>) = JSONObject(json).run {
            MaskedAddressServerResponse(
                maskedEmail = stringOrEmptyAsNull("maskedEmail"),
                maskedPhone = stringOrEmptyAsNull("maskedPhone"),
            )
        }
    }
}

internal data class PasswordPolicyServerResponse(
    val minLength: Int,
    val lowercase: Boolean,
    val uppercase: Boolean,
    val number: Boolean,
    val nonAlphanumeric: Boolean,
) {
    companion object {
        fun fromJson(json: String, cookies: List<HttpCookie>) = JSONObject(json).run {
            PasswordPolicyServerResponse(
                minLength = getInt("minLength"),
                lowercase = optBoolean("lowercase"),
                uppercase = optBoolean("uppercase"),
                number = optBoolean("number"),
                nonAlphanumeric = optBoolean("nonAlphanumeric"),
            )
        }
    }
}

internal data class EnchantedLinkServerResponse(
    val linkId: String,
    val pendingRef: String,
    val maskedEmail: String? = null,
    val maskedPhone: String? = null,
) {
    companion object {
        fun fromJson(json: String, cookies: List<HttpCookie>) = JSONObject(json).run {
            EnchantedLinkServerResponse(
                linkId = getString("linkId"),
                pendingRef = getString("pendingRef"),
                maskedEmail = stringOrEmptyAsNull("maskedEmail"),
                maskedPhone = stringOrEmptyAsNull("maskedPhone"),
            )
        }
    }
}

@Suppress("ArrayInDataClass")
internal data class TotpServerResponse(
    val provisioningUrl: String,
    val image: ByteArray,
    val key: String,
) {
    companion object {
        fun fromJson(json: String, cookies: List<HttpCookie>) = JSONObject(json).run {
            TotpServerResponse(
                provisioningUrl = getString("provisioningURL"),
                image = android.util.Base64.decode(getString("image").toByteArray(), android.util.Base64.DEFAULT),
                key = getString("key"),
            )
        }
    }
}

internal data class OAuthServerResponse(
    val url: String,
) {
    companion object {
        fun fromJson(json: String, cookies: List<HttpCookie>) = JSONObject(json).run {
            OAuthServerResponse(
                url = getString("url")
            )
        }
    }
}

internal data class OAuthNativeStartServerResponse(
    var clientId: String,
    var stateId: String,
    var nonce: String?,
    var implicit: Boolean
) {
    companion object {
        fun fromJson(json: String, cookies: List<HttpCookie>) = fromJsonObject(JSONObject(json))

        fun fromJsonObject(json: JSONObject) = json.run {
            OAuthNativeStartServerResponse(
                clientId = getString("clientId"),
                stateId = getString("stateId"),
                nonce = stringOrEmptyAsNull("nonce"),
                implicit = getBoolean("implicit"),
            )
        }
    }
}

internal data class PasskeyStartServerResponse(
    var transactionId: String,
    var options: String,
    var create: Boolean
) {
    companion object {
        fun fromJson(json: String, cookies: List<HttpCookie>) = JSONObject(json).run {
            PasskeyStartServerResponse(
                transactionId = getString("transactionId"),
                options = getString("options"),
                create = getBoolean("create"),
            )
        }
    }
}

internal data class RestoreCredentialsStartServerResponse(
    val transactionId: String,
    val options: String,
) {
    companion object {
        fun fromJson(json: String, cookies: List<HttpCookie>) = JSONObject(json).run {
            RestoreCredentialsStartServerResponse(
                transactionId = getString("transactionId"),
                options = getString("options"),
            )
        }
    }
}

internal data class WalletStartServerResponse(
    val transactionId: String,
    val requests: JSONArray,
) {
    companion object {
        fun fromJson(json: String, cookies: List<HttpCookie>) = JSONObject(json).run {
            WalletStartServerResponse(
                transactionId = getString("transactionId"),
                requests = getJSONArray("requests"),
            )
        }
    }
}

internal data class WalletFinishServerResponse(
    val walletId: String?,
    val docType: String,
    val jurisdiction: String,
    val claims: Map<String, Any>,
    val missing: List<List<String>>,
) {
    companion object {
        fun fromJson(json: String, cookies: List<HttpCookie>) = JSONObject(json).run {
            WalletFinishServerResponse(
                walletId = stringOrEmptyAsNull("walletId"),
                docType = optString("docType"),
                jurisdiction = optString("jurisdiction"),
                claims = optionalMap("claims"),
                missing = optJSONArray("missing")?.toObjectList()?.map { it.optJSONArray("path")?.toStringList() ?: emptyList() } ?: emptyList(),
            )
        }
    }
}

internal data class SsoServerResponse(
    val url: String,
) {
    companion object {
        fun fromJson(json: String, cookies: List<HttpCookie>) = JSONObject(json).run {
            SsoServerResponse(
                url = getString("url")
            )
        }
    }
}
