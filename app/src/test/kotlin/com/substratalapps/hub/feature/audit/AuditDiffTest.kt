package com.substratalapps.hub.feature.audit

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Test

class AuditDiffTest {
    @Test
    fun `only changed, added and removed keys are listed, sorted`() {
        val before = buildJsonObject { put("status", "active"); put("name", "x"); put("gone", 1) }
        val after = buildJsonObject { put("status", "disabled"); put("name", "x"); put("added", true) }
        val changes = diff(before, after)
        assertEquals(listOf("added", "gone", "status"), changes.map { it.key })
        assertEquals(JsonPrimitive("disabled"), changes.last().after)
        assertEquals(null, changes.first().before)
    }

    @Test
    fun `no snapshots means no changes`() {
        assertEquals(emptyList<FieldChange>(), diff(null, null))
    }

    @Test
    fun `actions read as words`() {
        assertEquals("Entitlement disabled", actionLabel("entitlement.disabled"))
        assertEquals("User sessions revoked", actionLabel("user.sessions_revoked"))
    }
}
