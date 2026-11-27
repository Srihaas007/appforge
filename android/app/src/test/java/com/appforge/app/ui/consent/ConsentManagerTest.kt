package com.appforge.app.ui.consent

import android.content.Context
import android.content.SharedPreferences
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.*

/**
 * Unit tests for ConsentManager.
 */
class ConsentManagerTest {
    
    private lateinit var mockContext: Context
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockEditor: SharedPreferences.Editor
    
    @Before
    fun setup() {
        mockContext = mock(Context::class.java)
        mockPrefs = mock(SharedPreferences::class.java)
        mockEditor = mock(SharedPreferences.Editor::class.java)
        
        `when`(mockContext.getSharedPreferences(anyString(), anyInt())).thenReturn(mockPrefs)
        `when`(mockPrefs.edit()).thenReturn(mockEditor)
        `when`(mockEditor.putBoolean(anyString(), anyBoolean())).thenReturn(mockEditor)
        `when`(mockEditor.putString(anyString(), anyString())).thenReturn(mockEditor)
        `when`(mockEditor.putLong(anyString(), anyLong())).thenReturn(mockEditor)
    }
    
    @Test
    fun `initial state has no consents`() {
        `when`(mockPrefs.getBoolean(anyString(), anyBoolean())).thenReturn(false)
        `when`(mockPrefs.getString(anyString(), isNull())).thenReturn(null)
        `when`(mockPrefs.getLong(anyString(), anyLong())).thenReturn(0L)
        
        val manager = ConsentManager(mockContext)
        
        assertFalse(manager.hasAcceptedPrivacy())
        assertFalse(manager.hasAcceptedTerms())
        assertFalse(manager.hasVerifiedAge())
        assertFalse(manager.hasAllConsents())
    }
    
    @Test
    fun `acceptPrivacy records consent`() {
        `when`(mockPrefs.getBoolean(anyString(), anyBoolean())).thenReturn(false)
        
        val manager = ConsentManager(mockContext)
        manager.acceptPrivacy()
        
        verify(mockEditor).putBoolean("privacy_accepted", true)
        verify(mockEditor).putString("privacy_version", ConsentManager.CURRENT_PRIVACY_VERSION)
        verify(mockEditor).apply()
    }
    
    @Test
    fun `acceptTerms records consent`() {
        `when`(mockPrefs.getBoolean(anyString(), anyBoolean())).thenReturn(false)
        
        val manager = ConsentManager(mockContext)
        manager.acceptTerms()
        
        verify(mockEditor).putBoolean("terms_accepted", true)
        verify(mockEditor).putString("terms_version", ConsentManager.CURRENT_TERMS_VERSION)
        verify(mockEditor).apply()
    }
    
    @Test
    fun `verifyAge records consent`() {
        `when`(mockPrefs.getBoolean(anyString(), anyBoolean())).thenReturn(false)
        
        val manager = ConsentManager(mockContext)
        manager.verifyAge()
        
        verify(mockEditor).putBoolean("age_verified", true)
        verify(mockEditor).apply()
    }
    
    @Test
    fun `acceptAll records all consents`() {
        `when`(mockPrefs.getBoolean(anyString(), anyBoolean())).thenReturn(false)
        
        val manager = ConsentManager(mockContext)
        manager.acceptAll()
        
        verify(mockEditor).putBoolean("privacy_accepted", true)
        verify(mockEditor).putBoolean("terms_accepted", true)
        verify(mockEditor).putBoolean("age_verified", true)
    }
    
    @Test
    fun `hasAllConsents requires all three`() {
        // Set up state where only some are accepted
        `when`(mockPrefs.getBoolean("privacy_accepted", false)).thenReturn(true)
        `when`(mockPrefs.getString("privacy_version", null)).thenReturn(ConsentManager.CURRENT_PRIVACY_VERSION)
        `when`(mockPrefs.getBoolean("terms_accepted", false)).thenReturn(true)
        `when`(mockPrefs.getString("terms_version", null)).thenReturn(ConsentManager.CURRENT_TERMS_VERSION)
        `when`(mockPrefs.getBoolean("age_verified", false)).thenReturn(false)
        
        val manager = ConsentManager(mockContext)
        
        assertTrue(manager.hasAcceptedPrivacy())
        assertTrue(manager.hasAcceptedTerms())
        assertFalse(manager.hasVerifiedAge())
        assertFalse(manager.hasAllConsents())
        assertTrue(manager.hasAllConsents(requireAge = false))
    }
    
    @Test
    fun `outdated privacy version requires re-consent`() {
        `when`(mockPrefs.getBoolean("privacy_accepted", false)).thenReturn(true)
        `when`(mockPrefs.getString("privacy_version", null)).thenReturn("0.9")
        
        val manager = ConsentManager(mockContext)
        
        // Privacy accepted but version is outdated
        assertFalse(manager.hasAcceptedPrivacy())
    }
    
    @Test
    fun `privacy notice text is not empty`() {
        `when`(mockPrefs.getBoolean(anyString(), anyBoolean())).thenReturn(false)
        
        val manager = ConsentManager(mockContext)
        val text = manager.getPrivacyNoticeText()
        
        assertTrue(text.isNotEmpty())
        assertTrue(text.contains("Privacy Notice"))
        assertTrue(text.contains("UK GDPR"))
    }
    
    @Test
    fun `terms text is not empty`() {
        `when`(mockPrefs.getBoolean(anyString(), anyBoolean())).thenReturn(false)
        
        val manager = ConsentManager(mockContext)
        val text = manager.getTermsText()
        
        assertTrue(text.isNotEmpty())
        assertTrue(text.contains("Terms of Service"))
    }
    
    @Test
    fun `age verification text mentions 18 plus`() {
        `when`(mockPrefs.getBoolean(anyString(), anyBoolean())).thenReturn(false)
        
        val manager = ConsentManager(mockContext)
        val text = manager.getAgeVerificationText()
        
        assertTrue(text.contains("18"))
    }
}
