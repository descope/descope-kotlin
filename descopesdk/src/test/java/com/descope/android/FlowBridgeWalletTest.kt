package com.descope.android

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowBridgeWalletTest {
    @Test
    fun parsesWalletGetKeepingRequestOrder() {
        val json = """{"type":"walletGet","payload":{"transactionId":"tx1","requests":[{"protocol":"openid4vp-v1-signed","data":{"a":1}},{"protocol":"openid4vp-v1-signed","data":{"b":2}}]}}"""
        val request = FlowBridgeRequest.fromJson(json) as FlowBridgeRequest.WalletGet
        assertEquals("walletGet", request.type)
        assertEquals("tx1", request.transactionId)
        assertEquals(2, request.requests.length())
        assertEquals(1, request.requests.getJSONObject(0).getJSONObject("data").getInt("a"))
        assertEquals(2, request.requests.getJSONObject(1).getJSONObject("data").getInt("b"))
    }

    @Test
    fun writesWalletResponse() {
        val response = FlowBridgeResponse.Wallet("tx1", "openid4vp-v1-signed", "vp-token")
        assertEquals("walletGet", response.typeName)
        val payload = JSONObject(response.payload)
        assertEquals("tx1", payload.getString("transactionId"))
        assertEquals("openid4vp-v1-signed", payload.getString("walletProtocol"))
        assertEquals("vp-token", payload.getString("response"))
    }

    @Test
    fun writesFailureWithReason() {
        val payload = JSONObject(FlowBridgeResponse.Failure("WalletNoPresentation", "cancelled", "closed").payload)
        assertEquals("WalletNoPresentation", payload.getString("failure"))
        assertEquals("cancelled", payload.getString("failureReason"))
        assertEquals("closed", payload.getString("failureMessage"))
    }

    @Test
    fun writesFailureWithoutReason() {
        val payload = JSONObject(FlowBridgeResponse.Failure("PasskeyCancelled").payload)
        assertEquals("PasskeyCancelled", payload.getString("failure"))
        assertFalse(payload.has("failureReason"))
        assertFalse(payload.has("failureMessage"))
        assertTrue(payload.length() == 1)
    }
}
