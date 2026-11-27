package com.appforge.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.appforge.app.ai.provider.AuthState
import com.appforge.app.legal.LegalDocuments
import com.appforge.app.permissions.GeneratedAppPermissionReviewer
import com.appforge.app.profile.LocalProfile
import com.appforge.app.ui.accounts.AiAccountUiState
import com.appforge.app.ui.accounts.AiAccountsScreen
import com.appforge.app.ui.legal.LegalHubScreen
import com.appforge.app.ui.onboarding.OnboardingScreen
import com.appforge.app.ui.permissions.PermissionReviewScreen
import com.appforge.app.ui.profile.LocalProfileScreen
import com.appforge.app.ui.settings.HostPermissionsScreen
import com.appforge.app.ui.settings.SettingsScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Compose UI content checks for the new Phase-2+ screens.
 * Run on emulator/device: ./gradlew :android:app:connectedDebugAndroidTest
 */
@RunWith(AndroidJUnit4::class)
class NewScreensUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun onboardingShowsWelcome() {
        composeRule.setContent {
            OnboardingScreen(onComplete = { _, _ -> }, onOpenDocument = {})
        }
        composeRule.onNodeWithText("AppForge").assertIsDisplayed()
        composeRule.onNodeWithText("Get started").assertIsDisplayed()
    }

    @Test
    fun settingsShowsLegalAndAiAccounts() {
        composeRule.setContent {
            SettingsScreen(
                profile = LocalProfile(displayName = "Ada"),
                onOpenLegal = {},
                onOpenProfile = {},
                onOpenAiAccounts = {},
                onOpenHostPermissions = {},
                onBack = {}
            )
        }
        composeRule.onNodeWithText("Legal").assertIsDisplayed()
        composeRule.onNodeWithText("AI accounts").assertIsDisplayed()
        composeRule.onNodeWithText("Local profile").assertIsDisplayed()
    }

    @Test
    fun legalHubShowsDraftBanner() {
        composeRule.setContent {
            LegalHubScreen(onOpenDocument = {}, onBack = {})
        }
        composeRule.onNodeWithText("Terms of Use").assertIsDisplayed()
        composeRule.onNodeWithText("Privacy Policy").assertIsDisplayed()
        composeRule.onNodeWithText("Acceptable Use").assertIsDisplayed()
        composeRule.onNodeWithText(LegalDocuments.DRAFT_BANNER, substring = true)
            .assertIsDisplayed()
    }

    @Test
    fun aiAccountsShowsUnsupportedProviders() {
        composeRule.setContent {
            AiAccountsScreen(
                state = AiAccountUiState(
                    chatgptState = AuthState.NotAuthenticated,
                    openRouterState = AuthState.NotAuthenticated
                ),
                onSignInChatGpt = {},
                onSignOutChatGpt = {},
                onSignInOpenRouter = {},
                onSignOutOpenRouter = {},
                onSaveOpenRouterApiKey = {},
                onBack = {}
            )
        }
        composeRule.onNodeWithText("ChatGPT").assertIsDisplayed()
        composeRule.onNodeWithText("OpenRouter").assertIsDisplayed()
        composeRule.onNodeWithText("Unsupported providers").assertIsDisplayed()
        composeRule.onNodeWithText("Claude subscription login").assertIsDisplayed()
        composeRule.onNodeWithText("Cursor login / CLI").assertIsDisplayed()
    }

    @Test
    fun localProfileExplainsNoCloudAccount() {
        composeRule.setContent {
            LocalProfileScreen(
                profile = LocalProfile(),
                onSaveName = {},
                onToggleAppLock = {},
                onBack = {}
            )
        }
        composeRule.onNodeWithText("Local profile").assertIsDisplayed()
        composeRule.onNodeWithText("App lock").assertIsDisplayed()
    }

    @Test
    fun hostPermissionsShowRationales() {
        composeRule.setContent {
            HostPermissionsScreen(onBack = {}, onRequestRuntime = {})
        }
        composeRule.onNodeWithText("Internet access").assertIsDisplayed()
        composeRule.onNodeWithText("Install apps").assertIsDisplayed()
    }

    @Test
    fun permissionReviewRequiresDangerousApproval() {
        val result = GeneratedAppPermissionReviewer().reviewManifestText(
            """
            <manifest>
              <uses-permission android:name="android.permission.INTERNET"/>
              <uses-permission android:name="android.permission.CAMERA"/>
            </manifest>
            """.trimIndent()
        )
        composeRule.setContent {
            PermissionReviewScreen(
                result = result,
                onApproveAndContinue = {},
                onCancel = {}
            )
        }
        composeRule.onNodeWithText("Permission review").assertIsDisplayed()
        composeRule.onNodeWithText("CAMERA").assertIsDisplayed()
        composeRule.onNodeWithText("INTERNET").assertIsDisplayed()
    }
}
