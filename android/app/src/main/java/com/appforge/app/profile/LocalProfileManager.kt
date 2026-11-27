package com.appforge.app.profile

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Optional LOCAL AppForge profile — name and optional app-lock only.
 * No server, no cloud sync, no account creation.
 *
 * See docs/decisions/cloud-accounts.md
 */
class LocalProfileManager(context: Context) {

    companion object {
        private const val PREFS_NAME = "local_profile"
        private const val KEY_DISPLAY_NAME = "display_name"
        private const val KEY_APP_LOCK_ENABLED = "app_lock_enabled"
        private const val KEY_ONBOARDING_COMPLETE = "onboarding_complete"
    }

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _profile = MutableStateFlow(load())
    val profile: Flow<LocalProfile> = _profile.asStateFlow()

    private fun load(): LocalProfile = LocalProfile(
        displayName = prefs.getString(KEY_DISPLAY_NAME, null),
        appLockEnabled = prefs.getBoolean(KEY_APP_LOCK_ENABLED, false),
        onboardingComplete = prefs.getBoolean(KEY_ONBOARDING_COMPLETE, false)
    )

    fun getProfile(): LocalProfile = _profile.value

    fun setDisplayName(name: String?) {
        val trimmed = name?.trim()?.takeIf { it.isNotEmpty() }
        prefs.edit().putString(KEY_DISPLAY_NAME, trimmed).apply()
        _profile.value = _profile.value.copy(displayName = trimmed)
    }

    fun setAppLockEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_APP_LOCK_ENABLED, enabled).apply()
        _profile.value = _profile.value.copy(appLockEnabled = enabled)
    }

    fun setOnboardingComplete(complete: Boolean = true) {
        prefs.edit().putBoolean(KEY_ONBOARDING_COMPLETE, complete).apply()
        _profile.value = _profile.value.copy(onboardingComplete = complete)
    }

    fun clear() {
        prefs.edit().clear().apply()
        _profile.value = LocalProfile()
    }
}

data class LocalProfile(
    val displayName: String? = null,
    val appLockEnabled: Boolean = false,
    val onboardingComplete: Boolean = false
) {
    val hasName: Boolean get() = !displayName.isNullOrBlank()
}
