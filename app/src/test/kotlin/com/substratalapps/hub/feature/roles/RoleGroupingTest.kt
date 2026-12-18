package com.substratalapps.hub.feature.roles

import com.substratalapps.hub.network.Permission
import org.junit.Assert.assertEquals
import org.junit.Test

class RoleGroupingTest {
    @Test
    fun `permissions group by their prefix, sorted`() {
        val groups = groupByPrefix(
            listOf(Permission("users.list"), Permission("users.manage"), Permission("app.timetrack.export"), Permission("audit.view")),
        )
        assertEquals(listOf("app.timetrack", "audit", "users"), groups.keys.toList())
        assertEquals(listOf("users.list", "users.manage"), groups.getValue("users").map { it.key })
    }
}
