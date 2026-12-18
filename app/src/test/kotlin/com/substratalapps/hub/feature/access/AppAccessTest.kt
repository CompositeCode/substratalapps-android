package com.substratalapps.hub.feature.access

import com.substratalapps.hub.network.Entitlement
import com.substratalapps.hub.network.GrantedVia
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class AppAccessTest {
    private val now = Instant.parse("2026-12-18T12:00:00Z")
    private fun path(status: String, source: String = "admin_grant", startsAt: String? = null, org: String? = null, decision: String? = null) =
        Entitlement("ent_${status}_$source", applicationId = "app_x", status = status, source = source, startsAt = startsAt,
            organizationId = org, grantedVia = decision?.let { GrantedVia(org, it) })

    @Test
    fun `any live path wins`() {
        assertEquals("active", AppAccess.resolve(listOf(path("disabled"), path("active", "subscription")), now))
    }

    @Test
    fun `a grant that hasn't started is scheduled`() {
        assertEquals("scheduled", AppAccess.resolve(listOf(path("active", startsAt = "2027-01-01T00:00:00Z")), now))
    }

    @Test
    fun `an org grant the person is excluded from doesn't count`() {
        assertEquals("none", AppAccess.resolve(listOf(path("active", "org_seat", org = "org_1", decision = "excluded")), now))
    }

    @Test
    fun `turned off beats expired and revoked`() {
        assertEquals("disabled", AppAccess.resolve(listOf(path("expired", "trial"), path("disabled")), now))
        assertEquals("none", AppAccess.resolve(emptyList(), now))
    }

    @Test
    fun `the personal path is the one without an organization`() {
        val app = AppAccess("app_x", "X", listOf(path("active", "org_seat", org = "org_1"), path("disabled")))
        assertEquals("ent_disabled_admin_grant", app.personal?.id)
        assertEquals(1, app.orgPaths.size)
    }
}
