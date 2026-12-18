package com.substratalapps.hub.data

import com.substratalapps.hub.network.ApiClientFactory
import com.substratalapps.hub.network.ApiConfig
import com.substratalapps.hub.network.ApiVersionMonitor
import com.substratalapps.hub.network.SubstratalApi
import dagger.Lazy
import com.substratalapps.hub.network.apiCall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class SessionRepositoryTest {
    private class MemoryStore(var session: StoredSession? = null) : SessionStore {
        override suspend fun read() = session
        override suspend fun write(session: StoredSession) { this.session = session }
        override suspend fun clear() { session = null }
    }

    private lateinit var server: MockWebServer
    private lateinit var store: MemoryStore
    private lateinit var sessions: SessionRepository
    private var clock = 1_000_000L
    private lateinit var api: SubstratalApi

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        store = MemoryStore(StoredSession("refresh-1", "usr_1", "ses_1"))
        lateinit var api: SubstratalApi
        val config = ApiConfig(userAgent = "test")
        val monitor = ApiVersionMonitor("1")
        val authApi = ApiClientFactory.api(config, ApiClientFactory.authOkHttp(config, monitor), server.url("/").toString())
        sessions = SessionRepository(Lazy { api }, authApi, store) { clock }
        val client = ApiClientFactory.okHttp(config, sessions, monitor)
        api = ApiClientFactory.api(config, client, server.url("/").toString())
        this.api = api
    }

    @After
    fun tearDown() = server.close()

    private fun session(access: String, refresh: String, expiresIn: Int = 900) = MockResponse.Builder()
        .addHeader("Content-Type", "application/json")
        .body("""{"token_type":"Bearer","access_token":"$access","expires_in":$expiresIn,"refresh_token":"$refresh","session_id":"ses_1","user_id":"usr_1"}""")
        .build()

    private fun error(status: Int, code: String) = MockResponse.Builder().code(status)
        .addHeader("Content-Type", "application/json")
        .body("""{"error":{"code":"$code","message":"x"}}""")
        .build()

    @Test
    fun `a stored session opens signed in without touching the network`() = runTest {
        sessions.restore()
        assertEquals(SessionState.SignedIn("usr_1", "ses_1"), sessions.session.value)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `the first request refreshes once and stores the rotated token`() = runTest {
        sessions.restore()
        server.enqueue(session("access-1", "refresh-2"))
        assertEquals("access-1", sessions.validAccessToken())
        assertEquals("refresh-2", store.session?.refreshToken)
        assertEquals("access-1", sessions.validAccessToken())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `losing the connection keeps the session`() = runTest {
        sessions.restore()
        server.close()
        assertNull(sessions.validAccessToken())
        assertEquals(SessionState.SignedIn("usr_1", "ses_1"), sessions.session.value)
        assertEquals("refresh-1", store.session?.refreshToken)
    }

    @Test
    fun `a rejected refresh token ends the session and says why`() = runTest {
        sessions.restore()
        server.enqueue(error(401, "session_revoked"))
        assertNull(sessions.validAccessToken())
        assertEquals(SessionState.SignedOut(endedBy = "session_revoked"), sessions.session.value)
        assertNull(store.session)
    }

    @Test
    fun `a server error during refresh doesn't sign the person out`() = runTest {
        sessions.restore()
        server.enqueue(error(503, "service_unavailable"))
        assertNull(sessions.validAccessToken())
        assertEquals(SessionState.SignedIn("usr_1", "ses_1"), sessions.session.value)
    }

    @Test
    fun `a token about to expire is refreshed before it's used`() = runTest {
        sessions.restore()
        server.enqueue(session("access-1", "refresh-2", expiresIn = 900))
        assertEquals("access-1", sessions.validAccessToken())
        clock += 850_000 // 50 s left: inside the 60 s margin
        server.enqueue(session("access-2", "refresh-3"))
        assertEquals("access-2", sessions.validAccessToken())
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `many requests at once on a restored session refresh once and don't deadlock`() = runTest {
        sessions.restore()
        server.dispatcher = object : mockwebserver3.Dispatcher() {
            override fun dispatch(request: mockwebserver3.RecordedRequest): MockResponse =
                if (request.target.startsWith("/auth/token/refresh")) {
                    Thread.sleep(200) // Long enough for every other call to be waiting on it.
                    session("access-1", "refresh-2")
                } else {
                    MockResponse.Builder().addHeader("Content-Type", "application/json").body("""{"id":"usr_1","status":"active"}""").build()
                }
        }
        val results = withContext(Dispatchers.IO) {
            withTimeout(10_000) {
                coroutineScope { (1..8).map { async { apiCall { api.getUser("me") }.id } }.awaitAll() }
            }
        }
        assertEquals(List(8) { "usr_1" }, results)
        assertEquals(1, (1..server.requestCount).count { server.takeRequest().target.startsWith("/auth/token/refresh") })
    }
}
