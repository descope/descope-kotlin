package com.descope.session

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.descope.internal.routes.convert
import com.descope.internal.routes.mockJwtResponse
import com.descope.sdk.DescopeAuth
import com.descope.types.DescopeException
import com.descope.types.RefreshResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Base64

@OptIn(ExperimentalCoroutinesApi::class)
class RestoreCredentialsRegistrationTest {

    private val user = DescopeSession(mockJwtResponse.convert()).user
    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private val restoreCredentials = FakeRestoreCredentials()
    private val storage = MemoryStorage()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun newSession_registeredAndSaved() {
        val manager = makeManager()
        manager.manageSession(makeSession("a"))
        run()
        assertEquals(listOf("a"), restoreCredentials.registered)
        assertTrue(manager.session!!.hasRestoreCredentials)
        assertEquals(manager.session!!.refreshJwt, storage.session!!.refreshJwt)
        assertEquals(manager.session!!.sessionJwt, storage.session!!.sessionJwt)
    }

    @Test
    fun registered_listenersNotified() {
        val manager = makeManager()
        val updates = mutableListOf<Boolean>()
        manager.addListener(object : DescopeSessionManager.Listener {
            override fun onUpdateTokens(session: DescopeSession) { updates.add(session.hasRestoreCredentials) }
            override fun onUpdateUser(session: DescopeSession) {}
        })
        manager.manageSession(makeSession("a"))
        run()
        assertEquals(listOf(true), updates)
    }

    @Test
    fun disabled_neverRegisters() {
        val manager = makeManager(enabled = false)
        manager.manageSession(makeSession("a"))
        run()
        assertEquals(0, restoreCredentials.attempts)
        assertFalse(manager.session!!.hasRestoreCredentials)
    }

    @Test
    fun alreadyRegistered_skipped() {
        val manager = makeManager()
        manager.manageSession(makeSession("a", registered = true))
        manager.updateTokens(RefreshResponse(makeToken("a", 900), null))
        run()
        assertEquals(0, restoreCredentials.attempts)
    }

    @Test
    fun expiredSession_skipped() {
        makeManager().manageSession(makeSession("a", refreshExpiresIn = -10))
        run()
        assertEquals(0, restoreCredentials.attempts)
    }

    @Test
    fun loadedSession_registeredAfterRefresh() {
        storage.session = makeSession("a")
        val manager = makeManager()
        run()
        assertEquals(0, restoreCredentials.attempts)

        manager.updateTokens(RefreshResponse(makeToken("a", 900), null))
        run()
        assertEquals(listOf("a"), restoreCredentials.registered)
        assertTrue(manager.session!!.hasRestoreCredentials)
    }

    @Test
    fun loadedExpiringSession_registeredWithNewToken() {
        storage.session = makeSession("a", sessionExpiresIn = 10)
        val manager = makeManager(MockAuth { RefreshResponse(makeToken("a", 600), makeToken("rotated", 7200)) })
        scope.async { manager.refreshSessionIfNeeded() }
        run()
        assertEquals(listOf("rotated"), restoreCredentials.registered)
        assertTrue(manager.session!!.hasRestoreCredentials)
    }

    @Test
    fun background_registeredOnRefreshInForeground() {
        val lifecycle = makeLifecycle(Lifecycle.State.CREATED)
        val manager = makeManager(lifecycle = lifecycle)
        manager.manageSession(makeSession("a"))
        run()
        assertEquals(0, restoreCredentials.attempts)

        lifecycle.currentState = Lifecycle.State.STARTED
        manager.updateTokens(RefreshResponse(makeToken("a", 900), null))
        run()
        assertEquals(listOf("a"), restoreCredentials.registered)
    }

    @Test
    fun failure_onlyRetriedOnNextLaunch() {
        val manager = makeManager()
        restoreCredentials.error = DescopeException.networkError
        manager.manageSession(makeSession("a"))
        run()
        restoreCredentials.error = null
        manager.updateTokens(RefreshResponse(makeToken("a", 900), null))
        manager.manageSession(manager.session!!)
        run()
        assertEquals(1, restoreCredentials.attempts)
        assertFalse(manager.session!!.hasRestoreCredentials)

        val relaunched = makeManager()
        relaunched.updateTokens(RefreshResponse(makeToken("a", 1200), null))
        run()
        assertTrue(relaunched.session!!.hasRestoreCredentials)
    }

    @Test
    fun rotatedWhileRegistering_keepsRotatedToken() {
        val manager = makeManager()
        restoreCredentials.gate = CompletableDeferred()
        manager.manageSession(makeSession("a"))
        run()
        manager.updateTokens(RefreshResponse(makeToken("a", 900), makeToken("rotated", 7200)))
        restoreCredentials.gate?.complete(Unit)
        run()
        assertEquals("rotated", manager.session!!.refreshToken.claims["fti"])
        assertEquals(1, restoreCredentials.attempts)
    }

    @Test
    fun managedAgainWhileRefreshing_registeredWithNewToken() {
        val refreshed = CompletableDeferred<RefreshResponse>()
        val session = makeSession("a", sessionExpiresIn = 10)
        storage.session = session
        val manager = makeManager(MockAuth { refreshed.await() })
        scope.async { manager.refreshSessionIfNeeded() }
        run()
        manager.manageSession(session)
        run()
        assertEquals(0, restoreCredentials.attempts)

        refreshed.complete(RefreshResponse(makeToken("a", 600), makeToken("rotated", 7200)))
        run()
        assertEquals(listOf("rotated"), restoreCredentials.registered)
    }

    @Test
    fun refreshWhileRegistering_waitsForRegistration() {
        val manager = makeManager()
        restoreCredentials.gate = CompletableDeferred()
        manager.manageSession(makeSession("a"))
        run()
        manager.refreshTriggerInterval = 1000_000
        val refresh = scope.async { manager.refreshSessionIfNeeded() }
        run()
        assertFalse(refresh.isCompleted)

        restoreCredentials.gate?.complete(Unit)
        run()
        assertTrue(refresh.isCompleted)
        assertTrue(manager.session!!.hasRestoreCredentials)
    }

    @Test
    fun failureWhileRefreshNeeded_refreshesSession() {
        val manager = makeManager(MockAuth { RefreshResponse(makeToken("a", 2000), null) })
        restoreCredentials.gate = CompletableDeferred()
        val session = makeSession("a")
        manager.manageSession(session)
        run()
        manager.refreshTriggerInterval = 1000_000
        val refresh = scope.async { manager.refreshSessionIfNeeded() }
        run()
        restoreCredentials.gate?.completeExceptionally(DescopeException.networkError)
        run()
        assertNull(refresh.getCompletionExceptionOrNull())
        assertNotEquals(session.sessionJwt, manager.session!!.sessionJwt)
        assertEquals(session.refreshJwt, manager.session!!.refreshJwt)
    }

    @Test
    fun sessionTokenReplacedWhileRegistering_keepsNewTokens() {
        val manager = makeManager()
        restoreCredentials.gate = CompletableDeferred()
        manager.manageSession(makeSession("a"))
        run()
        manager.updateTokens(RefreshResponse(makeToken("a", 900), null))
        restoreCredentials.gate?.complete(Unit)
        run()
        assertTrue(manager.session!!.hasRestoreCredentials)
    }

    @Test
    fun managedAgainWhileRegistering_keepsNewTokens() {
        val manager = makeManager()
        val session = makeSession("a")
        restoreCredentials.gate = CompletableDeferred()
        manager.manageSession(session)
        run()
        manager.manageSession(session)
        restoreCredentials.gate?.complete(Unit)
        run()
        assertEquals(1, restoreCredentials.attempts)
        assertTrue(manager.session!!.hasRestoreCredentials)
    }

    @Test
    fun switchingSessionsWhileRegistering_onlyLastRegistered() {
        val manager = makeManager()
        restoreCredentials.gate = CompletableDeferred()
        manager.manageSession(makeSession("a"))
        run()
        manager.manageSession(makeSession("b"))
        restoreCredentials.gate?.complete(Unit)
        run()
        assertEquals(listOf("b"), restoreCredentials.registered)
        assertEquals("b", manager.session!!.refreshToken.claims["fti"])
        assertTrue(manager.session!!.hasRestoreCredentials)
    }

    @Test
    fun signOutWhileRegistering_staysSignedOut() {
        val manager = makeManager()
        restoreCredentials.gate = CompletableDeferred()
        manager.manageSession(makeSession("a"))
        run()
        manager.clearSession()
        restoreCredentials.gate?.complete(Unit)
        run()
        assertNull(manager.session)
        assertNull(storage.session)
    }

    private fun run() = dispatcher.scheduler.advanceUntilIdle()

    private fun makeManager(auth: DescopeAuth = MockAuth { throw AssertionError("unexpected refresh") }, enabled: Boolean = true, lifecycle: Lifecycle? = null): DescopeSessionManager {
        return DescopeSessionManager(storage, auth, null, lifecycle).apply {
            periodicCheckFrequency = 0
            if (enabled) registerRestoreCredentials = restoreCredentials::register
        }
    }

    private fun makeSession(id: String, sessionExpiresIn: Long = 600, refreshExpiresIn: Long = 3600, registered: Boolean = false): DescopeSession {
        return DescopeSession(makeToken(id, sessionExpiresIn), makeToken(id, refreshExpiresIn, registered), user)
    }

    private fun makeLifecycle(state: Lifecycle.State): LifecycleRegistry {
        val owner = object : LifecycleOwner {
            val registry = LifecycleRegistry.createUnsafe(this)
            override val lifecycle: Lifecycle get() = registry
        }
        return owner.registry.apply { currentState = state }
    }
}

private fun makeToken(id: String, expiresIn: Long, registered: Boolean = false): Token {
    val now = System.currentTimeMillis() / 1000
    val registeredClaim = if (registered) ""","darc":true""" else ""
    val payload = """{"sub":"user","iss":"https://descope.com/bla/P123","iat":$now,"exp":${now + expiresIn},"fti":"$id"$registeredClaim}"""
    val encoder = Base64.getUrlEncoder().withoutPadding()
    return Token(listOf("{}", payload, "signature").joinToString(".") { encoder.encodeToString(it.toByteArray()) })
}

private class FakeRestoreCredentials {
    val registered = mutableListOf<String>()
    var attempts = 0
    var error: Exception? = null
    var gate: CompletableDeferred<Unit>? = null

    suspend fun register(refreshJwt: String): RefreshResponse {
        attempts++
        gate?.await()
        error?.let { throw it }
        val id = Token(refreshJwt).claims["fti"] as String
        registered.add(id)
        return RefreshResponse(makeToken(id, 2000), makeToken(id, 3700, registered = true))
    }
}

private class MemoryStorage : DescopeSessionStorage {
    var session: DescopeSession? = null
    override fun saveSession(session: DescopeSession) { this.session = session }
    override fun loadSession(): DescopeSession? = session
    override fun removeSession() { session = null }
}
