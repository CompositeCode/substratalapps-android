package com.substratalapps.hub.network

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import okhttp3.Interceptor
import okhttp3.Response

/** Responses other parts of the app react to, whichever screen made the call. */
enum class ApiEvent {
    /** `403`: the caller's rights may have changed, so Capabilities should be refetched. */
    FORBIDDEN,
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
        if (response.code == 403) events.emit(ApiEvent.FORBIDDEN)
        return response
    }
}
