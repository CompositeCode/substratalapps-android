package com.substratalapps.hub.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import retrofit2.HttpException
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.IOException
import java.time.Duration

val ApiJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
}

/** Builds the one OkHttp client and Retrofit service the app uses (CLIENT-ARCHITECTURE §4). */
object ApiClientFactory {
    fun okHttp(
        config: ApiConfig,
        tokens: SessionTokenProvider,
        versionMonitor: ApiVersionMonitor,
        events: ApiEvents = ApiEvents(),
    ): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(Duration.ofSeconds(10))
        .readTimeout(Duration.ofSeconds(30))
        .addInterceptor(ApiHeadersInterceptor(config, versionMonitor))
        .addInterceptor(AuthInterceptor(tokens))
        .addInterceptor(ApiEventsInterceptor(events))
        .authenticator(TokenRefreshAuthenticator(tokens))
        .build()

    /**
     * The client token refreshes go through. It has its own dispatcher and no auth interceptor: a
     * refresh started from inside [AuthInterceptor] must never wait for a slot that the requests
     * waiting on it are holding (OkHttp allows 5 per host), or every call deadlocks.
     */
    fun authOkHttp(config: ApiConfig, versionMonitor: ApiVersionMonitor): OkHttpClient = OkHttpClient.Builder()
        .dispatcher(Dispatcher())
        .connectTimeout(Duration.ofSeconds(10))
        .readTimeout(Duration.ofSeconds(30))
        .addInterceptor(ApiHeadersInterceptor(config, versionMonitor))
        .build()

    /** [baseUrl] defaults to the configured environment; tests point it at a local server. */
    fun api(config: ApiConfig, client: OkHttpClient, baseUrl: String = config.environment.baseUrl): SubstratalApi = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(client)
        .addConverterFactory(ApiJson.asConverterFactory("application/json; charset=utf-8".toMediaType()))
        .build()
        .create(SubstratalApi::class.java)
}

/** Runs an API call, turning HTTP and I/O failures into [ApiException] / [NetworkUnavailableException]. */
suspend fun <T> apiCall(block: suspend () -> T): T = try {
    block()
} catch (e: HttpException) {
    throw e.toApiException()
} catch (e: IOException) {
    throw NetworkUnavailableException(e)
}

fun HttpException.toApiException(): ApiException {
    val raw = response()
    val body = raw?.errorBody()?.string()
    val envelope = body?.let { runCatching { ApiJson.decodeFromString(ErrorEnvelope.serializer(), it) }.getOrNull() }
    return ApiException(
        status = code(),
        code = envelope?.error?.code ?: "http_${code()}",
        message = envelope?.error?.message ?: message(),
        details = envelope?.error?.details,
        requestId = raw?.headers()?.get("X-Request-Id"),
        retryAfterSeconds = raw?.headers()?.get("Retry-After")?.toLongOrNull(),
    )
}

/** Decodes the `oneOf` login response. */
fun decodeLoginResult(json: JsonObject): LoginResult =
    if (json["mfa_required"]?.jsonPrimitive?.boolean == true) {
        LoginResult.MfaRequired(ApiJson.decodeFromJsonElement(MfaChallenge.serializer(), json))
    } else {
        LoginResult.SignedIn(ApiJson.decodeFromJsonElement(AuthSession.serializer(), json))
    }

/** A resource with the `ETag` to send back as `If-Match` (Conventions → Concurrency). */
data class Versioned<T>(val value: T, val etag: String)

/**
 * For calls declared as `Response<T>`: returns the body and its `ETag`, or throws [ApiException]
 * like [apiCall] does. A missing `ETag` is a contract break, so it throws too.
 */
suspend fun <T : Any> versioned(block: suspend () -> Response<T>): Versioned<T> {
    val response = apiCall(block)
    if (!response.isSuccessful) throw HttpException(response).toApiException()
    val body = response.body() ?: throw ApiException(response.code(), "empty_body", "The response had no body.")
    val etag = response.headers()["ETag"] ?: throw ApiException(response.code(), "missing_etag", "The response had no ETag.")
    return Versioned(body, etag)
}

/** For `Response<Unit>` calls that answer 202/204 with no body. */
suspend fun noContent(block: suspend () -> Response<Unit>) {
    val response = apiCall(block)
    if (!response.isSuccessful) throw HttpException(response).toApiException()
}
