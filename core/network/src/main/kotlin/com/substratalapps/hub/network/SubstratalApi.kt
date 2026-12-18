package com.substratalapps.hub.network

import kotlinx.serialization.json.JsonObject
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.GET
import retrofit2.http.Headers
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * The Platform API operations the app calls so far. Paths are relative to the base URL and carry
 * no version; [ApiHeadersInterceptor] sends `Substratal-Version`. Grows screen by screen; the
 * full contract is openapi/openapi.yaml.
 */
interface SubstratalApi {
    @GET("health")
    suspend fun health(): Health

    @Headers("${AuthInterceptor.NO_AUTH}: true")
    @POST("auth/login")
    suspend fun login(@Body body: LoginRequest): JsonObject

    @Headers("${AuthInterceptor.NO_AUTH}: true")
    @POST("auth/mfa/verify")
    suspend fun verifyMfa(@Body body: MfaVerifyRequest): AuthSession

    @Headers("${AuthInterceptor.NO_AUTH}: true")
    @POST("auth/token/refresh")
    suspend fun refresh(@Body body: RefreshRequest): AuthSession

    @POST("auth/logout")
    suspend fun logout(@Body body: LogoutRequest)

    @GET("platform/settings")
    suspend fun platformSettings(): PlatformSettings

    @GET("users/{id}")
    suspend fun getUser(@Path("id") id: String = "me"): User

    /** With its `ETag`, for a later `If-Match` (see [versioned]). */
    @GET("users/{id}")
    suspend fun getUserVersioned(@Path("id") id: String): Response<User>

    @PATCH("users/{id}")
    suspend fun patchUser(@Path("id") id: String, @Header("If-Match") etag: String, @Body body: UserPatch): Response<User>

    @GET("users/{id}/profile")
    suspend fun getProfile(@Path("id") id: String): Profile

    @GET("users/{id}/sessions")
    suspend fun listSessions(
        @Path("id") id: String,
        @Query("limit") limit: Int = 25,
        @Query("cursor") cursor: String? = null,
    ): Page<Session>

    @DELETE("users/{id}/sessions/{sessionId}")
    suspend fun revokeSession(@Path("id") id: String, @Path("sessionId") sessionId: String): Response<Unit>

    @POST("users/{id}/sessions/revoke-all")
    suspend fun revokeAllSessions(@Path("id") id: String, @Body body: RevokeAllRequest = RevokeAllRequest()): RevokeAllResult

    @POST("users/{id}/invitation")
    suspend fun resendInvitation(@Path("id") id: String): Response<Unit>

    @DELETE("users/{id}/mfa/totp")
    suspend fun resetMfa(@Path("id") id: String): Response<Unit>

    @GET("users/{id}/entitlements")
    suspend fun listUserEntitlements(
        @Path("id") id: String,
        @Query("include_inactive") includeInactive: Boolean = true,
        @Query("limit") limit: Int = 100,
        @Query("cursor") cursor: String? = null,
    ): Page<Entitlement>

    @GET("entitlements/{id}")
    suspend fun getEntitlementVersioned(@Path("id") id: String): Response<Entitlement>

    @PATCH("entitlements/{id}")
    suspend fun patchEntitlement(@Path("id") id: String, @Header("If-Match") etag: String, @Body body: EntitlementPatch): Response<Entitlement>

    /** A `Response`, for the `Audit-Hot-Window-Start` header (events before it are archived). */
    @GET("audit-events")
    suspend fun listAuditEvents(
        @Query("limit") limit: Int = 25,
        @Query("cursor") cursor: String? = null,
        @Query("include") include: String? = "total",
        @Query("since") since: String? = null,
        @Query("actor_type") actorType: String? = null,
        @Query("actor_id") actorId: String? = null,
        @Query("action") action: String? = null,
        @Query("target_user_id") targetUserId: String? = null,
        @Query("application_id") applicationId: String? = null,
        @Query("request_id") requestId: String? = null,
    ): Response<Page<AuditEvent>>

    @GET("audit-events/{id}")
    suspend fun getAuditEvent(@Path("id") id: String): AuditEvent

    @GET("api-keys")
    suspend fun listApiKeys(
        @Query("limit") limit: Int = 25,
        @Query("cursor") cursor: String? = null,
        @Query("include") include: String? = "total",
        @Query("q") query: String? = null,
        @Query("mode") mode: String? = null,
        @Query("intended_use") intendedUse: String? = null,
        @Query("include_inactive") includeInactive: Boolean? = null,
    ): Page<ApiKey>

    @GET("api-keys/{id}")
    suspend fun getApiKey(@Path("id") id: String): ApiKey

    @POST("api-keys")
    suspend fun createApiKey(@Body body: ApiKeyCreate): ApiKey

    @PATCH("api-keys/{id}")
    suspend fun patchApiKey(@Path("id") id: String, @Body body: ApiKeyPatch): ApiKey

    @POST("api-keys/{id}/rotate")
    suspend fun rotateApiKey(@Path("id") id: String): ApiKey

    @DELETE("api-keys/{id}")
    suspend fun revokeApiKey(@Path("id") id: String): Response<Unit>

    @GET("permissions")
    suspend fun listPermissions(@Query("scope") scope: String, @Query("limit") limit: Int = 100): Page<Permission>

    @POST("auth/reauthenticate")
    suspend fun reauthenticate(@Body body: ReauthRequest): Reauthentication

    @GET("users")
    suspend fun listUsers(
        @Query("limit") limit: Int = 25,
        @Query("cursor") cursor: String? = null,
        @Query("status") status: String? = null,
        @Query("q") query: String? = null,
        @Query("role_id") roleId: String? = null,
    ): Page<User>

    @GET("users/{id}/roles")
    suspend fun listUserRoles(@Path("id") id: String = "me"): Page<UserRoleAssignment>

    @GET("roles")
    suspend fun listRoles(
        @Query("scope") scope: String = "platform",
        @Query("limit") limit: Int = 50,
        @Query("cursor") cursor: String? = null,
        @Query("include") include: String? = null,
    ): Page<Role>

    @GET("roles/{id}")
    suspend fun getRoleVersioned(@Path("id") id: String): Response<Role>

    @PATCH("roles/{id}")
    suspend fun patchRole(@Path("id") id: String, @Header("If-Match") etag: String, @Body body: RolePatch): Response<Role>

    @DELETE("roles/{id}")
    suspend fun deleteRole(@Path("id") id: String): Response<Unit>

    @GET("applications")
    suspend fun listApplications(
        @Query("limit") limit: Int = 25,
        @Query("cursor") cursor: String? = null,
        @Query("owned") owned: Boolean? = null,
        @Query("review_status") reviewStatus: String? = null,
    ): Page<ApplicationSummary>
}
