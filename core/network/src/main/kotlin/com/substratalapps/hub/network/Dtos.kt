package com.substratalapps.hub.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

// Hand-written models for the operations the skeleton calls. Field names follow openapi.yaml.
// Unknown fields are ignored, so additive API changes within a version never break decoding.

@Serializable
data class Health(val status: String)

@Serializable
data class LoginRequest(
    val email: String,
    val password: String,
    @SerialName("test_mode") val testMode: Boolean = false,
)

@Serializable
data class MfaVerifyRequest(
    @SerialName("mfa_token") val mfaToken: String,
    val code: String? = null,
    @SerialName("recovery_code") val recoveryCode: String? = null,
)

@Serializable
data class RefreshRequest(@SerialName("refresh_token") val refreshToken: String)

@Serializable
data class LogoutRequest(@SerialName("all_sessions") val allSessions: Boolean = false)

@Serializable
data class AuthSession(
    @SerialName("token_type") val tokenType: String,
    @SerialName("access_token") val accessToken: String,
    @SerialName("expires_in") val expiresIn: Long,
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("refresh_token_expires_in") val refreshTokenExpiresIn: Long? = null,
    @SerialName("session_id") val sessionId: String,
    @SerialName("user_id") val userId: String,
    @SerialName("email_verified") val emailVerified: Boolean? = null,
)

@Serializable
data class MfaChallenge(
    @SerialName("mfa_required") val mfaRequired: Boolean,
    @SerialName("mfa_token") val mfaToken: String,
    val methods: List<String>,
    @SerialName("expires_in") val expiresIn: Long,
)

/** `POST /auth/login` returns either a session or an MFA challenge (`oneOf`). */
sealed interface LoginResult {
    data class SignedIn(val session: AuthSession) : LoginResult
    data class MfaRequired(val challenge: MfaChallenge) : LoginResult
}

@Serializable
data class PageInfo(
    @SerialName("next_cursor") val nextCursor: String? = null,
    @SerialName("has_more") val hasMore: Boolean = false,
    /** With `include=total`: rows matching the filters, counted up to 10,000 ([totalCapped] past that). */
    val total: Int? = null,
    @SerialName("total_capped") val totalCapped: Boolean = false,
)

@Serializable
data class Page<T>(val data: List<T>, val page: PageInfo)

@Serializable
data class User(
    val id: String,
    val email: String? = null,
    @SerialName("email_verified") val emailVerified: Boolean = false,
    @SerialName("pending_email") val pendingEmail: String? = null,
    val status: String,
    @SerialName("mfa_enabled") val mfaEnabled: Boolean = false,
    @SerialName("mfa_enrollment_required") val mfaEnrollmentRequired: Boolean = false,
    @SerialName("signup_application_id") val signupApplicationId: String? = null,
    @SerialName("test_mode") val testMode: Boolean = false,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("last_login_at") val lastLoginAt: String? = null,
    @SerialName("expires_at") val expiresAt: String? = null,
    val plan: String? = null,
    @SerialName("plan_sources") val planSources: List<PlanSource> = emptyList(),
)

/** What gives a User Standard: their own subscription (`user`) or an Organization's. */
@Serializable
data class PlanSource(val type: String, val id: String)

/** `PATCH /users/{id}` (sent with `If-Match`). Only the fields being changed are sent. */
@Serializable
data class UserPatch(val status: String? = null)

@Serializable
data class Profile(
    @SerialName("display_name") val displayName: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("contact_email") val contactEmail: String? = null,
)

@Serializable
data class Session(
    val id: String,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("last_seen_at") val lastSeenAt: String? = null,
    @SerialName("expires_at") val expiresAt: String? = null,
    @SerialName("ip_address") val ipAddress: String? = null,
    @SerialName("user_agent") val userAgent: String? = null,
    val amr: List<String> = emptyList(),
    val current: Boolean = false,
)

/**
 * One path to an Application for a person (Access Control → Step 1). `free` and `subscription`
 * rows are platform-managed: they can only be turned off and back on.
 */
@Serializable
data class Entitlement(
    val id: String,
    @SerialName("user_id") val userId: String? = null,
    @SerialName("organization_id") val organizationId: String? = null,
    @SerialName("application_id") val applicationId: String,
    val status: String,
    val source: String,
    @SerialName("order_id") val orderId: String? = null,
    @SerialName("starts_at") val startsAt: String? = null,
    @SerialName("ends_at") val endsAt: String? = null,
    @SerialName("disabled_reason") val disabledReason: String? = null,
    @SerialName("granted_via") val grantedVia: GrantedVia? = null,
) {
    val platformManaged: Boolean get() = source == "free" || source == "subscription"
}

@Serializable
data class GrantedVia(
    @SerialName("organization_id") val organizationId: String? = null,
    @SerialName("member_decision") val memberDecision: String? = null,
)

/** `PATCH /entitlements/{id}` (with `If-Match`): turning access off or on. */
@Serializable
data class EntitlementPatch(
    val status: String,
    @SerialName("disabled_reason") val disabledReason: String? = null,
)

/** Who did something: a person, an API key, or the platform itself. */
@Serializable
data class Actor(val type: String, val id: String)

@Serializable
data class AuditTarget(val type: String, val id: String)

/** One change to state, with snapshots of the target before and after (Audit Log). */
@Serializable
data class AuditEvent(
    val id: String,
    val action: String,
    val actor: Actor? = null,
    val target: AuditTarget? = null,
    @SerialName("target_user_id") val targetUserId: String? = null,
    @SerialName("application_id") val applicationId: String? = null,
    @SerialName("organization_id") val organizationId: String? = null,
    @SerialName("tenant_id") val tenantId: String? = null,
    val before: JsonObject? = null,
    val after: JsonObject? = null,
    @SerialName("request_id") val requestId: String? = null,
    val timestamp: String,
)

/**
 * A service or agent credential. [secret] is only ever present on the create and rotate responses,
 * is shown once (KEY-03), and is never stored, logged or cached.
 */
@Serializable
data class ApiKey(
    val id: String,
    val name: String,
    val scope: String,
    val permissions: List<String> = emptyList(),
    val mode: String,
    @SerialName("intended_use") val intendedUse: String = "service",
    @SerialName("restrict_destructive") val restrictDestructive: Boolean = false,
    @SerialName("expires_at") val expiresAt: String? = null,
    @SerialName("rate_limit_per_minute") val rateLimitPerMinute: Int? = null,
    @SerialName("secret_hint") val secretHint: String? = null,
    @SerialName("created_by") val createdBy: Actor? = null,
    @SerialName("last_used_at") val lastUsedAt: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("revoked_at") val revokedAt: String? = null,
    val secret: String? = null,
) {
    val revoked: Boolean get() = revokedAt != null

    /** Without the secret, for anything that outlives the reveal. */
    fun withoutSecret() = copy(secret = null)
}

@Serializable
data class ApiKeyCreate(
    val name: String,
    val scope: String,
    val permissions: List<String>,
    val mode: String,
    @SerialName("intended_use") val intendedUse: String,
    @SerialName("restrict_destructive") val restrictDestructive: Boolean,
    @SerialName("expires_at") val expiresAt: String? = null,
    @SerialName("rate_limit_per_minute") val rateLimitPerMinute: Int? = null,
)

/** `PATCH /api-keys/{id}`: only the editable fields, only when changed. */
@Serializable
data class ApiKeyPatch(
    val name: String? = null,
    val permissions: List<String>? = null,
    @SerialName("restrict_destructive") val restrictDestructive: Boolean? = null,
)

@Serializable
data class Permission(val key: String, val scope: String? = null, val description: String? = null)

/** `POST /auth/reauthenticate`: exactly one of the factors. */
@Serializable
data class ReauthRequest(val code: String? = null, @SerialName("recovery_code") val recoveryCode: String? = null)

@Serializable
data class Reauthentication(
    @SerialName("access_token") val accessToken: String,
    @SerialName("expires_in") val expiresIn: Long,
    @SerialName("mfa_verified_at") val mfaVerifiedAt: String? = null,
)

@Serializable
data class RevokeAllRequest(@SerialName("keep_current") val keepCurrent: Boolean = false)

@Serializable
data class RevokeAllResult(val revoked: Int)

@Serializable
data class ApplicationSummary(
    val id: String,
    val slug: String,
    val name: String,
    val description: String? = null,
    @SerialName("icon_url") val iconUrl: String? = null,
    val visibility: String? = null,
    @SerialName("access_tier") val accessTier: String? = null,
    @SerialName("review_status") val reviewStatus: String? = null,
)

@Serializable
data class UserRoleAssignment(
    @SerialName("user_id") val userId: String,
    @SerialName("role_id") val roleId: String,
    @SerialName("application_id") val applicationId: String? = null,
    val implicit: Boolean = false,
)

@Serializable
data class Role(
    val id: String,
    val name: String,
    val scope: String,
    val description: String? = null,
    val permissions: List<String> = emptyList(),
    val seed: Boolean = false,
    @SerialName("assignment_count") val assignmentCount: Int = 0,
)

/** `PATCH /roles/{id}` (with `If-Match`). `permissions` replaces the set wholesale. */
@Serializable
data class RolePatch(val description: String? = null, val permissions: List<String>? = null)

/** `GET /platform/settings`. [clientFlags] is only sent to a signed-in caller. */
@Serializable
data class PlatformSettings(
    @SerialName("signup_open") val signupOpen: Boolean = true,
    val announcement: Announcement? = null,
    @SerialName("client_flags") val clientFlags: Map<String, Boolean>? = null,
)

/** A platform-wide banner (GLB-03). [level] is `info`, `warning` or `critical`. */
@Serializable
data class Announcement(val text: String, val level: String = "info")

/** The standard error envelope: `{"error":{"code","message","details"}}`. */
@Serializable
data class ErrorEnvelope(val error: ErrorBody)

@Serializable
data class ErrorBody(val code: String, val message: String, val details: JsonObject? = null)
