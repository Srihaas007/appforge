package com.appforge.app.ai.provider

import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Manages AI providers and selection.
 * 
 * Responsibilities:
 * - Register and retrieve providers
 * - Handle provider selection and persistence
 * - Regional restrictions (AI Studio hidden for UK/EU/CH)
 * - Age verification requirements
 */
class ProviderManager(private val context: Context) {
    
    companion object {
        private const val PREFS_NAME = "ai_providers"
        private const val KEY_SELECTED_PROVIDER = "selected_provider"
        
        // UK/EU/CH country codes where AI Studio key input is hidden
        private val RESTRICTED_REGIONS = setOf(
            // EU member states
            "AT", "BE", "BG", "HR", "CY", "CZ", "DK", "EE", "FI", "FR",
            "DE", "GR", "HU", "IE", "IT", "LV", "LT", "LU", "MT", "NL",
            "PL", "PT", "RO", "SK", "SI", "ES", "SE",
            // EEA
            "IS", "LI", "NO",
            // UK and Switzerland
            "GB", "CH"
        )
    }
    
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    
    private val providers = mutableMapOf<String, AiProvider>()
    
    private val _selectedProvider = MutableStateFlow<AiProvider?>(null)
    val selectedProvider: Flow<AiProvider?> = _selectedProvider.asStateFlow()
    
    private val _availableProviders = MutableStateFlow<List<ProviderInfo>>(emptyList())
    val availableProviders: Flow<List<ProviderInfo>> = _availableProviders.asStateFlow()
    
    init {
        registerDefaultProviders()
        restoreSelectedProvider()
    }
    
    private fun registerDefaultProviders() {
        // Always register ChatGPT and OpenRouter
        registerProvider(ChatGptProvider(context))
        registerProvider(OpenRouterProvider(context))
        registerProvider(MockProvider())
        
        updateAvailableProviders()
    }
    
    /**
     * Register a provider.
     */
    fun registerProvider(provider: AiProvider) {
        providers[provider.providerId] = provider
        updateAvailableProviders()
    }
    
    /**
     * Get a provider by ID.
     */
    fun getProvider(providerId: String): AiProvider? {
        return providers[providerId]
    }
    
    /**
     * Get all registered providers.
     */
    fun getAllProviders(): List<AiProvider> {
        return providers.values.toList()
    }
    
    /**
     * Select a provider.
     */
    fun selectProvider(providerId: String): Boolean {
        val provider = providers[providerId] ?: return false
        
        _selectedProvider.value = provider
        prefs.edit().putString(KEY_SELECTED_PROVIDER, providerId).apply()
        
        return true
    }
    
    /**
     * Get the currently selected provider.
     */
    fun getSelectedProvider(): AiProvider? {
        return _selectedProvider.value
    }
    
    /**
     * Check if the user is in a region where AI Studio is restricted.
     */
    fun isAiStudioRestricted(): Boolean {
        val country = Locale.getDefault().country.uppercase()
        return country in RESTRICTED_REGIONS
    }
    
    /**
     * Check if a provider requires 18+ age confirmation.
     * Most providers require 18+ per their ToS.
     */
    fun requiresAgeConfirmation(providerId: String): Boolean {
        return when (providerId) {
            "chatgpt" -> true  // OpenAI requires 18+
            "openrouter" -> true  // OpenRouter requires 18+
            "mock" -> false
            else -> true
        }
    }
    
    /**
     * Get provider-specific age requirement message.
     */
    fun getAgeRequirementMessage(providerId: String): String? {
        return when (providerId) {
            "chatgpt" -> "You must be 18 or older to use ChatGPT per OpenAI's Terms of Service."
            "openrouter" -> "You must be 18 or older to use OpenRouter."
            else -> null
        }
    }
    
    private fun restoreSelectedProvider() {
        val savedId = prefs.getString(KEY_SELECTED_PROVIDER, null)
        if (savedId != null) {
            _selectedProvider.value = providers[savedId]
        }
    }
    
    private fun updateAvailableProviders() {
        val isRestricted = isAiStudioRestricted()
        
        _availableProviders.value = providers.values.map { provider ->
            ProviderInfo(
                id = provider.providerId,
                displayName = provider.displayName,
                requiresAuth = provider.requiresAuth,
                isAvailable = when (provider.providerId) {
                    "ai_studio" -> !isRestricted
                    else -> true
                },
                requires18Plus = requiresAgeConfirmation(provider.providerId),
                description = getProviderDescription(provider.providerId)
            )
        }.filter { it.isAvailable }
    }
    
    private fun getProviderDescription(providerId: String): String {
        return when (providerId) {
            "chatgpt" -> "Sign in with ChatGPT (Go/Plus/Pro/Business plans)"
            "openrouter" -> "Access multiple AI models including free options"
            "mock" -> "For testing only"
            else -> ""
        }
    }
}

/**
 * Info about an available provider for display in UI.
 */
data class ProviderInfo(
    val id: String,
    val displayName: String,
    val requiresAuth: Boolean,
    val isAvailable: Boolean,
    val requires18Plus: Boolean,
    val description: String
)
