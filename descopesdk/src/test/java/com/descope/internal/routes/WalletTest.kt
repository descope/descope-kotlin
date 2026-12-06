package com.descope.internal.routes

import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialInterruptedException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import com.descope.internal.http.WalletFinishServerResponse
import com.descope.internal.http.WalletStartServerResponse
import com.descope.types.DescopeException
import com.descope.types.DescopeWalletClaim
import com.descope.types.SignInOptions
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class WalletTest {
    @Test
    fun parsesStringData() {
        val result = parseWalletCredential("""{"protocol":"openid4vp-v1-signed","data":"vp-token"}""")
        assertTrue(result is WalletResult.Presentation)
        result as WalletResult.Presentation
        assertEquals("openid4vp-v1-signed", result.protocol)
        assertEquals("vp-token", result.response)
    }

    @Test
    fun stringifiesObjectData() {
        val result = parseWalletCredential("""{"protocol":"openid4vp-v1-unsigned","data":{"vp_token":{"mdl":["abc"]}}}""") as WalletResult.Presentation
        assertEquals("""{"vp_token":{"mdl":["abc"]}}""", result.response)
    }

    @Test
    fun failsWithoutProtocolOrData() {
        listOf(
            """{"data":"vp-token"}""",
            """{"protocol":null,"data":"vp-token"}""",
            """{"protocol":"openid4vp-v1-signed"}""",
            """{"protocol":"openid4vp-v1-signed","data":null}""",
            """{"protocol":"openid4vp-v1-signed","token":"vp-token"}""",
        ).forEach {
            val result = parseWalletCredential(it) as WalletResult.Failure
            assertEquals(WALLET_FAILED, result.failure)
            assertEquals("missing_data", result.reason)
        }
    }

    @Test
    fun failsOnInvalidJson() {
        val result = parseWalletCredential("not json") as WalletResult.Failure
        assertEquals(WALLET_FAILED, result.failure)
        assertEquals("invalid_credential", result.reason)
    }

    @Test
    fun mapsCredentialManagerErrors() {
        val cases = listOf(
            GetCredentialCancellationException("closed") to Pair(WALLET_NO_PRESENTATION, "cancelled"),
            NoCredentialException("none") to Pair(WALLET_NO_PRESENTATION, "no_credential"),
            GetCredentialUnsupportedException("old device") to Pair(WALLET_UNSUPPORTED, GetCredentialUnsupportedException("").type),
            GetCredentialProviderConfigurationException("no provider") to Pair(WALLET_UNSUPPORTED, GetCredentialProviderConfigurationException("").type),
            GetCredentialInterruptedException("retry") to Pair(WALLET_FAILED, GetCredentialInterruptedException("").type),
            IllegalStateException("boom") to Pair(WALLET_FAILED, "IllegalStateException"),
        )
        cases.forEach { (e, expected) ->
            val failure = walletFailure(e)
            assertEquals(expected.first, failure.failure)
            assertEquals(expected.second, failure.reason)
        }
        assertEquals("closed", walletFailure(GetCredentialCancellationException("closed")).message)
    }

    @Test
    fun mapsFailuresToErrors() {
        val cause = NoCredentialException("none")
        val cancelled = WalletResult.Failure(WALLET_NO_PRESENTATION, "no_credential", "none", cause).toException()
        assertEquals(DescopeException.walletCancelled, cancelled)
        assertEquals("none", cancelled.message)
        assertSame(cause, cancelled.cause)

        val unsupported = WalletResult.Failure(WALLET_UNSUPPORTED, "api_level").toException()
        assertEquals(DescopeException.walletUnsupported, unsupported)
        assertEquals("api_level", unsupported.message)
        assertNull(unsupported.cause)

        assertEquals(DescopeException.walletFailed, WalletResult.Failure(WALLET_FAILED, "missing_data").toException())
    }

    @Test
    fun signInRequests() = runTest {
        val options = listOf(SignInOptions.Mfa("refreshJwt"))
        val client = MockClient()
        client.response = WalletStartServerResponse("tx1", JSONArray())
        client.assert = { route: String, body: Map<String, Any?>, headers: Map<String, String>, _: Map<String, String?> ->
            assertEquals("auth/wallet/signin/start", route)
            assertEquals("loginId", body["loginId"])
            assertEquals("android:apk-key-hash:abc", body["origin"])
            assertEquals("Bearer p1:refreshJwt", headers["Authorization"])
            options.validate(body)
        }
        assertEquals("tx1", client.walletSignInStart("loginId", "android:apk-key-hash:abc", options).transactionId)

        client.response = mockJwtResponse
        client.assert = { route: String, body: Map<String, Any?>, _: Map<String, String>, _: Map<String, String?> ->
            assertEquals("auth/wallet/signin/finish", route)
            assertEquals(mapOf("transactionId" to "tx1", "protocol" to "openid4vp-v1-signed", "response" to "vp-token"), body)
        }
        assertEquals(jwt, client.walletSignInFinish("tx1", "openid4vp-v1-signed", "vp-token").convert().sessionToken.jwt)
        assertEquals(2, client.calls)
    }

    @Test
    fun enrollRequests() = runTest {
        val claims = listOf(DescopeWalletClaim(listOf("org.iso.18013.5.1", "given_name"), intentToRetain = true))
        val client = MockClient()
        client.response = WalletStartServerResponse("tx1", JSONArray())
        client.assert = { route: String, body: Map<String, Any?>, headers: Map<String, String>, _: Map<String, String?> ->
            assertEquals("auth/wallet/update/start", route)
            assertEquals("android:apk-key-hash:abc", body["origin"])
            assertEquals(listOf(mapOf("path" to listOf("org.iso.18013.5.1", "given_name"), "intentToRetain" to true)), body["claims"])
            assertEquals("Bearer p1:refreshJwt", headers["Authorization"])
        }
        client.walletEnrollStart("android:apk-key-hash:abc", claims, "refreshJwt")

        client.assert = { _: String, body: Map<String, Any?>, _: Map<String, String>, _: Map<String, String?> ->
            assertEquals(emptyList<Any>(), body["claims"])
        }
        client.walletEnrollStart("android:apk-key-hash:abc", emptyList(), "refreshJwt")

        client.response = WalletFinishServerResponse("w1", "org.iso.18013.5.1.mDL", "US-CA", emptyMap(), emptyList())
        client.assert = { route: String, body: Map<String, Any?>, _: Map<String, String>, _: Map<String, String?> ->
            assertEquals("auth/wallet/update/finish", route)
            assertEquals(mapOf("transactionId" to "tx1", "protocol" to "apple-native", "response" to "data"), body)
        }
        assertEquals("w1", client.walletEnrollFinish("tx1", "apple-native", "data").walletId)
        assertEquals(3, client.calls)
    }

    @Test
    fun verifyRequests() = runTest {
        val claims = listOf(DescopeWalletClaim(listOf("org.iso.18013.5.1", "age_over_18")))
        val client = MockClient()
        client.response = WalletStartServerResponse("tx1", JSONArray())
        client.assert = { route: String, body: Map<String, Any?>, headers: Map<String, String>, _: Map<String, String?> ->
            assertEquals("auth/wallet/verify/start", route)
            assertEquals("android:apk-key-hash:abc", body["origin"])
            assertEquals(listOf(mapOf("path" to listOf("org.iso.18013.5.1", "age_over_18"), "intentToRetain" to false)), body["claims"])
            assertNull(headers["Authorization"])
        }
        client.walletVerifyStart("android:apk-key-hash:abc", claims)

        client.response = WalletFinishServerResponse(null, "org.iso.18013.5.1.mDL", "US-CA", mapOf("org.iso.18013.5.1" to mapOf("age_over_18" to true)), emptyList())
        client.assert = { route: String, body: Map<String, Any?>, _: Map<String, String>, _: Map<String, String?> ->
            assertEquals("auth/wallet/verify/finish", route)
            assertEquals(mapOf("transactionId" to "tx1", "protocol" to "openid4vp-v1-unsigned", "response" to "vp-token"), body)
        }
        val document = client.walletVerifyFinish("tx1", "openid4vp-v1-unsigned", "vp-token").convert()
        assertNull(document.walletId)
        assertEquals(mapOf("org.iso.18013.5.1" to mapOf("age_over_18" to true)), document.claims)
        assertEquals(2, client.calls)
    }

    @Test
    fun decodesStartResponse() {
        val response = WalletStartServerResponse.fromJson("""{"transactionId":"tx1","requests":[{"protocol":"openid4vp-v1-signed","data":{"request":"jwt"}}]}""", emptyList())
        assertEquals("tx1", response.transactionId)
        assertEquals("openid4vp-v1-signed", response.requests.getJSONObject(0).getString("protocol"))
    }

    @Test
    fun decodesEnrolledDocument() {
        val json = """{"walletId":"w1","docType":"org.iso.18013.5.1.mDL","jurisdiction":"US-CA","protocol":"openid4vp-v1-unsigned",""" +
            """"claims":{"org.iso.18013.5.1":{"given_name":"Andy","age_over_21":true}},"missing":[{"path":["org.iso.18013.5.1","portrait"]}],""" +
            """"origin":"android:apk-key-hash:abc","encrypted":false,"verifiedAt":1764781746}"""
        val document = WalletFinishServerResponse.fromJson(json, emptyList()).convert()
        assertEquals("w1", document.walletId)
        assertEquals("org.iso.18013.5.1.mDL", document.docType)
        assertEquals("US-CA", document.jurisdiction)
        assertEquals(mapOf("org.iso.18013.5.1" to mapOf("given_name" to "Andy", "age_over_21" to true)), document.claims)
        assertEquals(listOf(listOf("org.iso.18013.5.1", "portrait")), document.missing)
    }
}
