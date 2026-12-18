package com.substratalapps.hub.feature.access

import com.substratalapps.hub.network.ApiException
import com.substratalapps.hub.network.Entitlement
import com.substratalapps.hub.network.EntitlementPatch
import com.substratalapps.hub.network.SubstratalApi
import com.substratalapps.hub.network.versioned
import javax.inject.Inject

/**
 * Turns one Entitlement on or off with `If-Match` (Conventions → Concurrency). List rows carry no
 * ETag, so it reads the row first. On `409 version_conflict` it rereads and re-applies once: the
 * person asked for an on/off state, which stays meaningful whatever changed in between.
 */
class EntitlementSwitch @Inject constructor(private val api: SubstratalApi) {
    suspend fun set(id: String, status: String, reason: String?): Entitlement {
        repeat(2) { attempt ->
            val current = versioned { api.getEntitlementVersioned(id) }
            try {
                return versioned {
                    api.patchEntitlement(id, current.etag, EntitlementPatch(status = status, disabledReason = reason?.takeIf { status == "disabled" }))
                }.value
            } catch (e: ApiException) {
                if (e.code != "version_conflict" || attempt == 1) throw e
            }
        }
        error("unreachable")
    }
}
