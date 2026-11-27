package com.appforge.app.profile

import android.content.Context
import android.content.SharedPreferences
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.*
import org.mockito.Mockito.*

class LocalProfileManagerTest {

    private lateinit var context: Context
    private lateinit var prefs: SharedPreferences
    private lateinit var editor: SharedPreferences.Editor
    private val store = mutableMapOf<String, Any?>()

    @Before
    fun setup() {
        context = mock(Context::class.java)
        prefs = mock(SharedPreferences::class.java)
        editor = mock(SharedPreferences.Editor::class.java)

        `when`(context.getSharedPreferences(anyString(), anyInt())).thenReturn(prefs)
        `when`(prefs.edit()).thenReturn(editor)
        `when`(editor.putString(anyString(), any())).thenAnswer {
            store[it.getArgument(0)] = it.getArgument(1)
            editor
        }
        `when`(editor.putBoolean(anyString(), anyBoolean())).thenAnswer {
            store[it.getArgument(0)] = it.getArgument(1)
            editor
        }
        `when`(editor.clear()).thenAnswer {
            store.clear()
            editor
        }
        `when`(prefs.getString(anyString(), isNull())).thenAnswer {
            store[it.getArgument(0)] as? String ?: it.getArgument(1)
        }
        `when`(prefs.getBoolean(anyString(), anyBoolean())).thenAnswer {
            store[it.getArgument(0)] as? Boolean ?: it.getArgument(1)
        }
    }

    @Test
    fun `default profile is empty and onboarding incomplete`() {
        val manager = LocalProfileManager(context)
        val profile = manager.getProfile()
        assertNull(profile.displayName)
        assertFalse(profile.appLockEnabled)
        assertFalse(profile.onboardingComplete)
    }

    @Test
    fun `setDisplayName stores trimmed name`() {
        val manager = LocalProfileManager(context)
        manager.setDisplayName("  Ada  ")
        assertEquals("Ada", manager.getProfile().displayName)
        assertTrue(manager.getProfile().hasName)
    }

    @Test
    fun `blank name clears display name`() {
        val manager = LocalProfileManager(context)
        manager.setDisplayName("Ada")
        manager.setDisplayName("   ")
        assertNull(manager.getProfile().displayName)
    }

    @Test
    fun `app lock and onboarding flags persist`() {
        val manager = LocalProfileManager(context)
        manager.setAppLockEnabled(true)
        manager.setOnboardingComplete(true)
        assertTrue(manager.getProfile().appLockEnabled)
        assertTrue(manager.getProfile().onboardingComplete)
    }

    @Test
    fun `clear resets profile`() {
        val manager = LocalProfileManager(context)
        manager.setDisplayName("Ada")
        manager.setAppLockEnabled(true)
        manager.clear()
        assertNull(manager.getProfile().displayName)
        assertFalse(manager.getProfile().appLockEnabled)
    }
}
