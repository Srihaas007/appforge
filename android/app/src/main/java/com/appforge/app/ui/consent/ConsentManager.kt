package com.appforge.app.ui.consent

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Manages user consent for privacy, terms, and age verification.
 * 
 * UK GDPR-style consent requirements:
 * - Privacy notice acceptance
 * - Terms of service acceptance  
 * - Age verification (18+ where required)
 * 
 * All consents are recorded with timestamps.
 */
class ConsentManager(context: Context) {
    
    companion object {
        private const val PREFS_NAME = "user_consent"
        
        private const val KEY_PRIVACY_ACCEPTED = "privacy_accepted"
        private const val KEY_PRIVACY_TIMESTAMP = "privacy_timestamp"
        private const val KEY_PRIVACY_VERSION = "privacy_version"
        
        private const val KEY_TERMS_ACCEPTED = "terms_accepted"
        private const val KEY_TERMS_TIMESTAMP = "terms_timestamp"
        private const val KEY_TERMS_VERSION = "terms_version"
        
        private const val KEY_AGE_VERIFIED = "age_verified"
        private const val KEY_AGE_TIMESTAMP = "age_timestamp"
        
        const val CURRENT_PRIVACY_VERSION = "1.0"
        const val CURRENT_TERMS_VERSION = "1.1"
    }
    
    private val prefs: SharedPreferences = 
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    
    private val _consentState = MutableStateFlow(loadConsentState())
    val consentState: Flow<ConsentState> = _consentState.asStateFlow()
    
    private fun loadConsentState(): ConsentState {
        return ConsentState(
            privacyAccepted = prefs.getBoolean(KEY_PRIVACY_ACCEPTED, false),
            privacyVersion = prefs.getString(KEY_PRIVACY_VERSION, null),
            privacyTimestamp = prefs.getLong(KEY_PRIVACY_TIMESTAMP, 0),
            
            termsAccepted = prefs.getBoolean(KEY_TERMS_ACCEPTED, false),
            termsVersion = prefs.getString(KEY_TERMS_VERSION, null),
            termsTimestamp = prefs.getLong(KEY_TERMS_TIMESTAMP, 0),
            
            ageVerified = prefs.getBoolean(KEY_AGE_VERIFIED, false),
            ageTimestamp = prefs.getLong(KEY_AGE_TIMESTAMP, 0)
        )
    }
    
    /**
     * Check if user has accepted current privacy notice.
     */
    fun hasAcceptedPrivacy(): Boolean {
        val state = _consentState.value
        return state.privacyAccepted && state.privacyVersion == CURRENT_PRIVACY_VERSION
    }
    
    /**
     * Check if user has accepted current terms.
     */
    fun hasAcceptedTerms(): Boolean {
        val state = _consentState.value
        return state.termsAccepted && state.termsVersion == CURRENT_TERMS_VERSION
    }
    
    /**
     * Check if user has verified they are 18+.
     */
    fun hasVerifiedAge(): Boolean {
        return _consentState.value.ageVerified
    }
    
    /**
     * Check if all required consents are in place.
     */
    fun hasAllConsents(requireAge: Boolean = true): Boolean {
        return hasAcceptedPrivacy() && 
               hasAcceptedTerms() && 
               (!requireAge || hasVerifiedAge())
    }
    
    /**
     * Record privacy notice acceptance.
     */
    fun acceptPrivacy() {
        val timestamp = System.currentTimeMillis()
        prefs.edit()
            .putBoolean(KEY_PRIVACY_ACCEPTED, true)
            .putString(KEY_PRIVACY_VERSION, CURRENT_PRIVACY_VERSION)
            .putLong(KEY_PRIVACY_TIMESTAMP, timestamp)
            .apply()
        
        _consentState.value = _consentState.value.copy(
            privacyAccepted = true,
            privacyVersion = CURRENT_PRIVACY_VERSION,
            privacyTimestamp = timestamp
        )
    }
    
    /**
     * Record terms acceptance.
     */
    fun acceptTerms() {
        val timestamp = System.currentTimeMillis()
        prefs.edit()
            .putBoolean(KEY_TERMS_ACCEPTED, true)
            .putString(KEY_TERMS_VERSION, CURRENT_TERMS_VERSION)
            .putLong(KEY_TERMS_TIMESTAMP, timestamp)
            .apply()
        
        _consentState.value = _consentState.value.copy(
            termsAccepted = true,
            termsVersion = CURRENT_TERMS_VERSION,
            termsTimestamp = timestamp
        )
    }
    
    /**
     * Record age verification.
     */
    fun verifyAge() {
        val timestamp = System.currentTimeMillis()
        prefs.edit()
            .putBoolean(KEY_AGE_VERIFIED, true)
            .putLong(KEY_AGE_TIMESTAMP, timestamp)
            .apply()
        
        _consentState.value = _consentState.value.copy(
            ageVerified = true,
            ageTimestamp = timestamp
        )
    }
    
    /**
     * Accept all consents at once (for combined consent screen).
     */
    fun acceptAll(includeAge: Boolean = true) {
        acceptPrivacy()
        acceptTerms()
        if (includeAge) {
            verifyAge()
        }
    }
    
    /**
     * Clear all consents (for testing or account deletion).
     */
    fun clearAllConsents() {
        prefs.edit().clear().apply()
        _consentState.value = ConsentState()
    }
    
    /**
     * Get the privacy notice text (UK GDPR style).
     */
    fun getPrivacyNoticeText(): String = """
        |Privacy Notice
        |
        |AppForge processes your data as follows:
        |
        |Data We Collect:
        |• Your app project files and source code (stored locally on your device)
        |• Conversation history with AI providers (sent to the AI service you choose)
        |• Authentication tokens for AI services (encrypted and stored locally)
        |
        |How We Use Your Data:
        |• To compile and build Android apps on your device
        |• To send your prompts to your chosen AI provider for code generation
        |• To remember your project history and preferences
        |
        |Third-Party Services:
        |When you use an AI provider (ChatGPT, OpenRouter, etc.), your prompts 
        |and project context are sent to that provider. Each provider has their 
        |own privacy policy that applies to data you send them.
        |
        |Data Retention:
        |• All project data stays on your device
        |• AI conversation history is not stored by AppForge
        |• You can delete all data by uninstalling the app
        |
        |Your Rights:
        |Under UK GDPR, you have the right to:
        |• Access your data (all stored locally)
        |• Delete your data (uninstall the app)
        |• Withdraw consent (disable AI features)
        |
        |Contact: See the GitHub repository for issue reporting.
        |
        |Version: ${CURRENT_PRIVACY_VERSION}
    """.trimMargin()
    
    /**
     * Get the terms of service text.
     */
    fun getTermsText(): String = """
        |Terms of Service
        |
        |By using AppForge, you agree to:
        |
        |1. Use at Your Own Risk
        |AppForge compiles code on your device. Generated code is not reviewed 
        |for security or correctness. You are responsible for reviewing any 
        |code before distributing apps.
        |
        |2. AI Provider Terms
        |Using ChatGPT requires accepting OpenAI's Terms of Service.
        |Using OpenRouter requires accepting OpenRouter's Terms of Service.
        |You are responsible for complying with these third-party terms.
        |
        |3. No Warranty
        |AppForge is provided "as is" without warranty. We are not liable for 
        |any damages from using the app or generated code.
        |
        |4. Generated Content
        |You own the apps you create. However, you must ensure generated code 
        |does not infringe any intellectual property rights.
        |
        |5. License
        |AppForge is licensed under the Business Source License 1.1.
        |Personal, educational, research and evaluation use is free.
        |Commercial use needs a paid license. Generated apps belong to you.
        |The source code is available on GitHub.
        |
        |Version: ${CURRENT_TERMS_VERSION}
    """.trimMargin()
    
    /**
     * Get age verification text.
     */
    fun getAgeVerificationText(): String = """
        |Age Verification Required
        |
        |The AI services used by AppForge require users to be 18 years or older:
        |
        |• OpenAI (ChatGPT): Requires users to be 18+
        |• OpenRouter: Requires users to be 18+
        |
        |By continuing, you confirm that you are 18 years of age or older.
        |
        |If you are under 18, you may not use the AI features of this app.
    """.trimMargin()
}

/**
 * Current consent state.
 */
data class ConsentState(
    val privacyAccepted: Boolean = false,
    val privacyVersion: String? = null,
    val privacyTimestamp: Long = 0,
    
    val termsAccepted: Boolean = false,
    val termsVersion: String? = null,
    val termsTimestamp: Long = 0,
    
    val ageVerified: Boolean = false,
    val ageTimestamp: Long = 0
) {
    val needsPrivacyUpdate: Boolean
        get() = privacyVersion != null && 
                privacyVersion != ConsentManager.CURRENT_PRIVACY_VERSION
    
    val needsTermsUpdate: Boolean
        get() = termsVersion != null && 
                termsVersion != ConsentManager.CURRENT_TERMS_VERSION
}
