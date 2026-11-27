package com.appforge.app.permissions

import org.junit.Assert.*
import org.junit.Test

class AppForgePermissionsTest {

    @Test
    fun `host permissions include internet and install packages with rationales`() {
        val perms = AppForgePermissions.hostPermissions()
        assertTrue(perms.isNotEmpty())

        val byTitle = perms.associateBy { it.title }
        assertTrue(byTitle.containsKey("Internet access"))
        assertTrue(byTitle.containsKey("Install apps"))

        perms.forEach { info ->
            assertTrue("Rationale missing for ${info.title}", info.rationale.length > 20)
            assertTrue(info.permission.isNotBlank())
        }
    }

    @Test
    fun `internet does not require runtime request`() {
        val internet = AppForgePermissions.hostPermissions()
            .first { it.title == "Internet access" }
        assertFalse(internet.requiresRuntimeRequest)
        assertEquals(AppForgePermissions.RiskLevel.NORMAL, internet.riskLevel)
    }
}
