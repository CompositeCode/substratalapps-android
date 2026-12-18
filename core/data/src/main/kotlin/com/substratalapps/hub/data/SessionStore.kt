package com.substratalapps.hub.data

/**
 * The persisted half of a session. The refresh token is the secret; the ids aren't, and are kept
 * so the app can open signed in while offline and refresh once it has a connection.
 */
data class StoredSession(val refreshToken: String, val userId: String, val sessionId: String)

interface SessionStore {
    suspend fun read(): StoredSession?
    suspend fun write(session: StoredSession)
    suspend fun clear()
}
