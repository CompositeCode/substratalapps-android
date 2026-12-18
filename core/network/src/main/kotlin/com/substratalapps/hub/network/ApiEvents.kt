package com.substratalapps.hub.network

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import okhttp3.Interceptor
import okhttp3.Response

/** Responses other parts of the app react to, whichever screen made the call. */
sealed interface ApiEvent {
    /** `403`: the caller's rights may have changed, so Capabilities should be refetched. */
    data object Forbidden : ApiEvent

    /**
     * `501 not_implemented` for [path] (no version prefix): the feature isn't live on this API, so
     * its flag goes off for the session. (A 404 doesn't count: it's also what a deleted item gives.)
     */
    data class NotImplemented(val path: String) : ApiEvent
}

class ApiEvents {
    private val events = MutableSharedFlow<ApiEvent>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val flow: SharedFlow<ApiEvent> = events.asSharedFlow()

    internal fun emit(event: ApiEvent) {
        events.tryEmit(event)
    }
}

/** Reports API-wide signals (see [ApiEvent]) from every response. */
class ApiEventsInterceptor(private val events: ApiEvents) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        when (response.code) {
            403 -> events.emit(ApiEvent.Forbidden)
            501 -> events.emit(ApiEvent.NotImplemented(chain.request().url.encodedPath))
        }
        return response
    }
}
