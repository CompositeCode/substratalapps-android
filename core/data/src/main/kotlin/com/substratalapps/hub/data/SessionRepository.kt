package com.substratalapps.hub.data

import com.substratalapps.hub.network.ApiException
import com.substratalapps.hub.network.AuthSession
import com.substratalapps.hub.network.LoginRequest
import com.substratalapps.hub.network.LoginResult
import com.substratalapps.hub.network.LogoutRequest
import com.substratalapps.hub.network.MfaChallenge
import com.substratalapps.hub.network.MfaVerifyRequest
import com.substratalapps.hub.network.NetworkUnavailableException
import com.substratalapps.hub.network.ReauthRequest
import com.substratalapps.hub.network.RefreshRequest
import com.substratalapps.hub.network.SessionTokenProvider
import com.substratalapps.hub.network.SubstratalApi
import com.substratalapps.hub.network.apiCall
import com.substratalapps.hub.network.decodeLoginResult
import dagger.Lazy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import javax.inject.Inject
import javax.inject.Singleton

sealed interface SessionState {
    data object Restoring : SessionState

    /**
     * [endedBy] is the API error code when the API ended the session (it expired, was revoked on
     * another device, the account was suspended), or null when the person signed out themselves.
     */
    data class SignedOut(val endedBy: String? = null) : SessionState
    data class MfaRequired(val challenge: MfaChallenge) : SessionState
    data class SignedIn(val userId: String, val sessionId: String) : SessionState
}

/**
 * Owns the platform session: sign-in, MFA, restore on launch, single-flight and proactive refresh,
 * and sign-out (CLIENT-ARCHITECTURE §3). The access token lives in memory only; the refresh token
 * and session ids in [SessionStore].
 */
@Singleton
class SessionRepository internal constructor(
    // Lazy: the API's OkHttp client depends on this class as its SessionTokenProvider.
    private val api: Lazy<SubstratalApi>,
    // Refreshes use their own client (ApiClientFactory.authOkHttp), never the one they're called from.
    private val authApi: SubstratalApi,
    private val store: SessionStore,
    private val now: () -> Long,
) : SessionTokenProvider {
    @Inject constructor(api: Lazy<SubstratalApi>, @AuthApi authApi: SubstratalApi, store: SessionStore) :
        this(api, authApi, store, System::currentTimeMillis)

    private val state = MutableStateFlow<SessionState>(SessionState.Restoring)
    val session: StateFlow<SessionState> = state.asStateFlow()

    @Volatile private var accessToken: String? = null
    @Volatile private var accessExpiresAt = 0L
    private val refreshLock = Any()

    override fun validAccessToken(): String? {
        if (state.value !is SessionState.SignedIn) return null
        val token = accessToken
        if (token != null && now() < accessExpiresAt - REFRESH_MARGIN_MS) return token
        // None yet (opened offline) or about to expire: renew first, falling back to the current one.
        return refreshBlocking(token) ?: token
    }

    /**
     * Called on launch. With a stored session the app opens signed in straight away, even offline.
     * There's no access token yet, so the first request refreshes (single-flight, through
     * [validAccessToken]); refreshing here as well could race it and reuse the rotated token.
     * Only the API rejecting the refresh token ends the session.
     */
    suspend fun restore() {
        val stored = store.read()
        state.value = if (stored == null) SessionState.SignedOut() else SessionState.SignedIn(stored.userId, stored.sessionId)
    }

    suspend fun signIn(email: String, password: String): LoginResult {
        val result = decodeLoginResult(apiCall { api.get().login(LoginRequest(email.trim(), password)) })
        when (result) {
            is LoginResult.SignedIn -> adopt(result.session)
            is LoginResult.MfaRequired -> state.value = SessionState.MfaRequired(result.challenge)
        }
        return result
    }

    suspend fun verifyMfa(code: String?, recoveryCode: String?) {
        val challenge = (state.value as? SessionState.MfaRequired)?.challenge
            ?: error("No MFA challenge in progress")
        adopt(apiCall { api.get().verifyMfa(MfaVerifyRequest(challenge.mfaToken, code = code, recoveryCode = recoveryCode)) })
    }

    /**
     * Step-up (`POST /auth/reauthenticate`): proves a second factor again so operations marked
     * step-up work for the next 10 minutes. The API returns a new access token for the same session;
     * the refresh token is unchanged.
     */
    suspend fun reauthenticate(code: String?, recoveryCode: String?) {
        val result = apiCall { api.get().reauthenticate(ReauthRequest(code = code, recoveryCode = recoveryCode)) }
        accessToken = result.accessToken
        accessExpiresAt = now() + result.expiresIn * 1000
    }

    fun cancelMfa() {
        state.value = SessionState.SignedOut()
    }

    /** Sign out = `POST /auth/logout`, then wipe credentials (CLIENT-ARCHITECTURE §3 rule 4). */
    suspend fun signOut(allSessions: Boolean = false) {
        runCatching { apiCall { api.get().logout(LogoutRequest(allSessions)) } }
        endSession(endedBy = null)
    }

    override fun refreshBlocking(failedAccessToken: String?): String? = synchronized(refreshLock) {
        // Another thread already refreshed while this one waited: reuse its token.
        accessToken?.let { if (it != failedAccessToken && now() < accessExpiresAt - REFRESH_MARGIN_MS) return it }
        runBlocking {
            val stored = store.read() ?: return@runBlocking null
            if (refresh(stored)) accessToken else null
        }
    }

    /** Returns true when a new access token was adopted. */
    private suspend fun refresh(stored: StoredSession): Boolean = try {
        adopt(apiCall { authApi.refresh(RefreshRequest(stored.refreshToken)) })
        true
    } catch (e: NetworkUnavailableException) {
        false // Keep the session; the next request tries again.
    } catch (e: ApiException) {
        // 401 (invalid, reused or revoked refresh token) or 403 (suspended, expired test user):
        // the session is over. Anything else (429, 5xx) is temporary.
        if (e.status == 401 || e.status == 403) endSession(endedBy = e.code)
        false
    }

    private suspend fun adopt(session: AuthSession) {
        store.write(StoredSession(session.refreshToken, session.userId, session.sessionId))
        accessToken = session.accessToken
        accessExpiresAt = now() + session.expiresIn * 1000
        state.value = SessionState.SignedIn(session.userId, session.sessionId)
    }

    private suspend fun endSession(endedBy: String?) {
        accessToken = null
        accessExpiresAt = 0
        store.clear()
        state.value = SessionState.SignedOut(endedBy)
    }

    private companion object {
        /** Refresh this long before the access token expires (CLIENT-ARCHITECTURE §3 rule 2). */
        const val REFRESH_MARGIN_MS = 60_000L
    }
}
