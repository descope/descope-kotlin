package com.descope.android

import com.descope.types.DescopeException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowBridgeRequestTest {
    @Test
    fun parsesUnknownTypeAsUnsupported() {
        val request = FlowBridgeRequest.fromJson("""{"type":"futureThing","payload":{"x":1}}""")
        assertTrue(request is FlowBridgeRequest.Unsupported)
        assertEquals("futureThing", request.type)
    }

    @Test
    fun parsesUnknownTypeWithoutPayloadAsUnsupported() {
        val request = FlowBridgeRequest.fromJson("""{"type":"futureThing"}""")
        assertEquals("futureThing", (request as FlowBridgeRequest.Unsupported).type)
    }

    @Test
    fun failsFlowOnMalformedJson() {
        for (json in listOf("{not json", "{}", """{"type":"walletGet"}""", """{"type":"walletGet","payload":{"transactionId":"tx1"}}""", """{"type":"webauthnGet","payload":{"options":"o"}}""")) {
            val e = assertThrows(json, DescopeException::class.java) { FlowBridgeRequest.fromJson(json) }
            assertEquals(json, DescopeException.flowFailed, e)
        }
    }

    @Test
    fun writesUnsupportedFailure() {
        val response = FlowBridgeResponse.Failure("BridgeRequestUnsupported", "futureThing")
        assertEquals("failure", response.typeName)
        assertEquals("""{"failure":"BridgeRequestUnsupported","failureReason":"futureThing"}""", response.payload)
    }
}
