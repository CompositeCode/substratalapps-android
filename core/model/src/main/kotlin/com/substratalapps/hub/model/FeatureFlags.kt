package com.substratalapps.hub.model

/**
 * Client feature flags (CLIENT-ARCHITECTURE §10). The API's `client_flags` from
 * `GET /platform/settings` override this build's defaults; a gated endpoint answering 404 or 501
 * turns its flag off for the rest of the session.
 */
object FeatureFlags {
    /**
     * This build's defaults, used for any flag the API doesn't send and when the call fails.
     * MVP features are on; Phase 2/3 ones are off until the platform turns them on.
     */
    val defaults: Map<String, Boolean> = mapOf(
        "sso" to false,
        "passkeys" to false,
        "organizations" to true,
        "org_grants" to false,
        "app_profiles" to false,
        "app_settings" to false,
        "app_roles" to false,
        "webhooks" to false,
        "notifications" to false,
        "push" to false,
        "push_credentials" to false,
        "send_notifications" to false,
        "billing" to false,
        "billing_upgrade_android" to false,
        "tier_changes" to false,
        "hosted_launch" to false,
        "scim" to false,
        "app_registration_self_service" to false,
        "audit_export" to false,
    )

    /** Screens a flag hides entirely. Screens not listed aren't flag-gated. */
    private val screenFlags: Map<String, String> = buildMap {
        listOf("NTF-01", "NTF-02", "NTF-03", "NTF-04", "NTF-05").forEach { put(it, "notifications") }
        put("NTF-06", "send_notifications")
        put("APL-07", "push_credentials")
        listOf("BIL-01", "BIL-02", "BIL-03").forEach { put(it, "billing") }
        listOf("WHK-01", "WHK-02", "WHK-03", "WHK-04").forEach { put(it, "webhooks") }
        listOf("ORG-01", "ORG-02", "ORG-03", "ORG-04", "ORG-05", "ORG-08", "ORG-09").forEach { put(it, "organizations") }
        listOf("ORG-06", "ORG-07").forEach { put(it, "org_grants") }
        put("APP-04", "app_profiles")
        put("SET-02", "app_settings")
        put("APL-05", "app_roles")
    }

    /** API path prefixes behind a flag: a 404/501 from one turns the flag off (paths without the version). */
    private val pathFlags: List<Pair<Regex, String>> = listOf(
        Regex("^/users/[^/]+/(notifications|devices)") to "notifications",
        Regex("^/applications/[^/]+/push-credentials|^/push-credentials") to "push_credentials",
        Regex("^/users/[^/]+/subscription|^/users/me/billing|^/organizations/[^/]+/(subscription|billing)") to "billing",
        Regex("^/webhooks|^/webhook-deliveries") to "webhooks",
        Regex("^/auth/sso/") to "sso",
        Regex("^/organizations/[^/]+/scim-token") to "scim",
        Regex("^/audit-exports") to "audit_export",
        Regex("^/users/[^/]+/mfa/passkeys|^/auth/(mfa|reauthenticate)/passkey-options") to "passkeys",
    )

    fun flagForScreen(screenId: String): String? = screenFlags[screenId]

    fun flagForPath(path: String): String? = pathFlags.firstOrNull { (pattern, _) -> pattern.containsMatchIn(path) }?.second

    /** Server values win over defaults; flags switched off this session (404/501) win over both. */
    fun resolve(server: Map<String, Boolean>?, disabledThisSession: Set<String>): Map<String, Boolean> =
        (defaults + server.orEmpty()).mapValues { (name, on) -> on && name !in disabledThisSession }
}
