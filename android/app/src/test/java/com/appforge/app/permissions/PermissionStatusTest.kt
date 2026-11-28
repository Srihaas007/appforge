package com.appforge.app.permissions

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * PermissionStatus must always reflect the system, not an in-memory cache.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PermissionStatusTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
    }

    @Test
    fun `snapshot reflects notification grant from system`() {
        val shadowApp = Shadows.shadowOf(context as Application)
        shadowApp.grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        // Enable notifications at NotificationManager level
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        Shadows.shadowOf(nm).setNotificationsEnabled(true)

        val snap = PermissionStatus.snapshot(context)
        assertTrue(snap.notificationsGranted)
    }

    @Test
    fun `isRuntimeGranted returns false when POST_NOTIFICATIONS not granted`() {
        val shadowApp = Shadows.shadowOf(context as Application)
        shadowApp.denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

        assertFalse(
            PermissionStatus.isRuntimeGranted(context, Manifest.permission.POST_NOTIFICATIONS)
        )
    }

    @Test
    fun `needingUserAction excludes already granted runtime permissions`() {
        val shadowApp = Shadows.shadowOf(context as Application)
        shadowApp.grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        Shadows.shadowOf(nm).setNotificationsEnabled(true)

        val needing = PermissionStatus.needingUserAction(context)
        assertTrue(
            needing.none { it.permission == Manifest.permission.POST_NOTIFICATIONS }
        )
    }

    @Test
    fun `internet is treated as install-time granted`() {
        assertTrue(
            PermissionStatus.isRuntimeGranted(context, Manifest.permission.INTERNET)
        )
    }

    @Test
    fun `checkSelfPermission agrees with PermissionStatus for arbitrary runtime perm`() {
        val shadowApp = Shadows.shadowOf(context as Application)
        shadowApp.denyPermissions(Manifest.permission.CAMERA)
        assertEquals(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
            PermissionStatus.isRuntimeGranted(context, Manifest.permission.CAMERA)
        )
    }
}
