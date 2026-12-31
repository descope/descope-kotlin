package com.descope.internal.routes

import com.descope.internal.http.RestoreCredentialsStartServerResponse
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RestoreCredentialsTest {
    @Test
    fun registerRequests() = runTest {
        val client = MockClient()
        client.response = RestoreCredentialsStartServerResponse("tx1", "options")
        client.assert = { route: String, body: Map<String, Any?>, headers: Map<String, String>, _: Map<String, String?> ->
            assertEquals("auth/restorecredentials/register/start", route)
            assertTrue(body.isEmpty())
            assertEquals("Bearer p1:refreshJwt", headers["Authorization"])
        }
        assertEquals("tx1", client.restoreCredentialsRegisterStart("refreshJwt").transactionId)

        client.response = mockJwtResponse
        client.assert = { route: String, body: Map<String, Any?>, headers: Map<String, String>, _: Map<String, String?> ->
            assertEquals("auth/restorecredentials/register/finish", route)
            assertEquals(mapOf("transactionId" to "tx1", "response" to "data"), body)
            assertEquals("Bearer p1:refreshJwt", headers["Authorization"])
        }
        val refreshResponse = client.restoreCredentialsRegisterFinish("tx1", "data", "refreshJwt").toRefreshResponse()
        assertEquals(mockJwtResponse.refreshJwt, refreshResponse.refreshToken?.jwt)
        assertEquals(mockJwtResponse.sessionJwt, refreshResponse.sessionToken.jwt)
        assertEquals(2, client.calls)
    }

    @Test
    fun restoreRequests() = runTest {
        val client = MockClient()
        client.response = RestoreCredentialsStartServerResponse("tx1", "options")
        client.assert = { route: String, body: Map<String, Any?>, headers: Map<String, String>, _: Map<String, String?> ->
            assertEquals("auth/restorecredentials/restore/start", route)
            assertTrue(body.isEmpty())
            assertNull(headers["Authorization"])
        }
        assertEquals("options", client.restoreCredentialsRestoreStart().options)

        client.response = mockJwtResponse
        client.assert = { route: String, body: Map<String, Any?>, headers: Map<String, String>, _: Map<String, String?> ->
            assertEquals("auth/restorecredentials/restore/finish", route)
            assertEquals(mapOf("transactionId" to "tx1", "response" to "data"), body)
            assertNull(headers["Authorization"])
        }
        assertEquals("userId", client.restoreCredentialsRestoreFinish("tx1", "data").convert().user.userId)
        assertEquals(2, client.calls)
    }

    @Test
    fun decodesStartResponse() {
        val json = """{"transactionId":"tx1","options":"{\"publicKey\":{\"challenge\":\"abc\"}}"}"""
        val response = RestoreCredentialsStartServerResponse.fromJson(json, emptyList())
        assertEquals("tx1", response.transactionId)
        assertEquals("""{"publicKey":{"challenge":"abc"}}""", response.options)
    }
}
