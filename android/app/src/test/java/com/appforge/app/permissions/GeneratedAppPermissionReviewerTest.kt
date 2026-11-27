package com.appforge.app.permissions

import org.junit.Assert.*
import org.junit.Test

class GeneratedAppPermissionReviewerTest {

    private val reviewer = GeneratedAppPermissionReviewer()

    @Test
    fun `parses and classifies normal dangerous and special`() {
        val xml = """
            <manifest>
              <uses-permission android:name="android.permission.INTERNET"/>
              <uses-permission android:name="android.permission.CAMERA"/>
              <uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW"/>
            </manifest>
        """.trimIndent()

        val result = reviewer.reviewManifestText(xml)

        assertEquals(3, result.permissions.size)
        assertTrue(result.needsApproval)
        assertFalse(result.hasBlocked)
        assertEquals(1, result.dangerousCount)
        assertEquals(1, result.specialCount)

        val byShort = result.permissions.associateBy { it.shortName }
        assertEquals(
            GeneratedAppPermissionReviewer.RiskLevel.NORMAL,
            byShort["INTERNET"]?.riskLevel
        )
        assertEquals(
            GeneratedAppPermissionReviewer.RiskLevel.DANGEROUS,
            byShort["CAMERA"]?.riskLevel
        )
        assertEquals(
            GeneratedAppPermissionReviewer.RiskLevel.SPECIAL,
            byShort["SYSTEM_ALERT_WINDOW"]?.riskLevel
        )
    }

    @Test
    fun `blocked permissions prevent proceed`() {
        val xml = """
            <manifest>
              <uses-permission android:name="android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"/>
            </manifest>
        """.trimIndent()

        val result = reviewer.reviewManifestText(xml)
        assertTrue(result.hasBlocked)
        assertFalse(result.canProceed(emptySet()))
    }

    @Test
    fun `dangerous permissions require approval set`() {
        val xml = """
            <manifest>
              <uses-permission android:name="android.permission.RECORD_AUDIO"/>
            </manifest>
        """.trimIndent()

        val result = reviewer.reviewManifestText(xml)
        assertFalse(result.canProceed(emptySet()))
        assertTrue(result.canProceed(setOf("android.permission.RECORD_AUDIO")))
    }

    @Test
    fun `empty manifest needs no approval`() {
        val result = reviewer.reviewManifestText("<manifest></manifest>")
        assertFalse(result.needsApproval)
        assertTrue(result.canProceed(emptySet()))
    }
}
