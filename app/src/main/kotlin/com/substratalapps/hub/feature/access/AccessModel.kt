package com.substratalapps.hub.feature.access

import com.substratalapps.hub.network.Entitlement
import java.time.Instant

/**
 * Everything one person has for one Application: the resolved status and every path to it.
 * [personal] is their own Entitlement (the one the AccessSwitch controls); org paths come from
 * Organizations they belong to.
 */
data class AppAccess(
    val applicationId: String,
    val appName: String,
    val paths: List<Entitlement>,
) {
    val personal: Entitlement? get() = paths.firstOrNull { it.organizationId == null }
    val orgPaths: List<Entitlement> get() = paths.filter { it.organizationId != null }

    /** Resolved status across paths (Access Control → Step 1): any live path wins. */
    val resolvedStatus: String get() = resolve(paths)

    companion object {
        fun resolve(paths: List<Entitlement>, now: Instant = Instant.now()): String {
            val active = paths.filter { it.status == "active" && it.grantedVia?.memberDecision != "excluded" }
            return when {
                active.any { it.startsAt == null || !Instant.parse(it.startsAt).isAfter(now) } -> "active"
                active.isNotEmpty() -> "scheduled"
                paths.any { it.status == "disabled" } -> "disabled"
                paths.any { it.status == "expired" } -> "expired"
                paths.any { it.status == "revoked" } -> "revoked"
                else -> "none"
            }
        }
    }
}

/** Human labels for Entitlement sources (COPY-AND-STATES). */
fun sourceLabel(source: String) = when (source) {
    "free" -> "Free (managed by Substratal)"
    "subscription" -> "Standard subscription (managed by Substratal)"
    "purchase" -> "Purchase"
    "trial" -> "Trial"
    "admin_grant" -> "Granted by an admin"
    "org_seat" -> "Organization seat"
    else -> source
}
