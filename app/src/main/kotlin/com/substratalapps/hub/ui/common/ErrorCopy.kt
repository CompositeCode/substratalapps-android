package com.substratalapps.hub.ui.common

import com.substratalapps.hub.network.ApiException
import com.substratalapps.hub.network.NetworkUnavailableException

/**
 * What to tell the person when an action fails, from COPY-AND-STATES → Errors. Screens with a
 * more specific message for a code check it first and fall back to this.
 */
fun errorMessage(error: Throwable): String = when (error) {
    is NetworkUnavailableException -> "You're offline. Check your connection and try again."
    is ApiException -> when (error.code) {
        "unauthenticated" -> "Your session ended. Sign in again."
        "session_revoked" -> "You were signed out from another device."
        "forbidden" -> "You don't have permission to do that."
        "not_found" -> "This item doesn't exist or was removed."
        "version_conflict" -> "This changed since you opened it. It's been reloaded."
        "invalid_status_transition" -> "That change isn't allowed."
        "disabled_reason_required" -> "Add a reason for turning this off."
        "entitlement_platform_managed" -> "This access is managed by Substratal. You can only turn it off or back on."
        "destructive_operation_restricted" -> "This key can't perform destructive actions."
        "rate_limited" -> "Too many attempts. Try again in ${error.retryAfterSeconds ?: 60}s."
        "unsupported_api_version" -> "This version of Substratal is no longer supported. Update to keep going."
        "service_unavailable" -> "Substratal is temporarily unavailable. Try again in a few minutes."
        else -> "Something went wrong on our side." + (error.requestId?.let { " Request ID $it" } ?: "")
    }
    else -> "Something went wrong. Try again."
}
