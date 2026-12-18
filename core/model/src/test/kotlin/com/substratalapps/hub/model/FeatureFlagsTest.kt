package com.substratalapps.hub.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FeatureFlagsTest {
    @Test
    fun `server flags override defaults and session switch-offs override both`() {
        val flags = FeatureFlags.resolve(mapOf("webhooks" to true, "brand_new" to true), disabledThisSession = setOf("organizations"))
        assertEquals(true, flags["webhooks"]) // default off, server on
        assertEquals(true, flags["brand_new"]) // unknown to this build, kept
        assertEquals(false, flags["organizations"]) // default on, 501 this session
        assertEquals(false, flags["billing"]) // default, server silent
    }

    @Test
    fun `no server answer means build defaults`() {
        assertEquals(FeatureFlags.defaults, FeatureFlags.resolve(null, emptySet()))
    }

    @Test
    fun `screens and paths map to their flags`() {
        assertEquals("notifications", FeatureFlags.flagForScreen("NTF-01"))
        assertNull(FeatureFlags.flagForScreen("USR-01"))
        assertEquals("notifications", FeatureFlags.flagForPath("/users/me/notifications/unread-count"))
        assertEquals("billing", FeatureFlags.flagForPath("/organizations/org_1/subscription"))
        assertEquals("passkeys", FeatureFlags.flagForPath("/users/usr_1/mfa/passkeys"))
        assertNull(FeatureFlags.flagForPath("/users/usr_1"))
    }

    @Test
    fun `every gated screen exists in the catalog`() {
        ScreenCatalog.all.map { it.id }.let { ids ->
            listOf("NTF-01", "APL-07", "BIL-01", "WHK-01", "ORG-06", "APP-04", "SET-02", "APL-05").forEach {
                assert(it in ids) { "$it missing from the catalog" }
            }
        }
    }
}
