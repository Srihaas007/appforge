package com.appforge.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.appforge.app.ai.provider.AuthState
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
import com.appforge.app.ui.theme.AppForgeTheme
import com.appforge.app.ui.theme.ThemeMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Compose UI content checks for redesign screens.
 * Run on emulator/device: ./gradlew :android:app:connectedDebugAndroidTest
 */
@RunWith(AndroidJUnit4::class)
class NewScreensUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun onboardingShowsWelcome() {
        composeRule.setContent {
            AppForgeTheme {
                OnboardingScreen(onComplete = { _, _ -> }, onOpenDocument = {})
            }
        }
        composeRule.onNodeWithText("AppForge").assertIsDisplayed()
        composeRule.onNodeWithText("Get started").assertIsDisplayed()
    }

    @Test
    fun settingsShowsLegalAndAiAccounts() {
        composeRule.setContent {
            AppForgeTheme {
                SettingsScreen(
                    profile = LocalProfile(displayName = "Ada"),
                    themeMode = ThemeMode.SYSTEM,
                    onThemeModeChange = {},
                    onOpenLegal = {},
                    onOpenProfile = {},
                    onOpenAiAccounts = {},
                    onOpenHostPermissions = {}
                )
            }
        }
        composeRule.onNodeWithText("Legal").assertIsDisplayed()
        composeRule.onNodeWithText("AI accounts").assertIsDisplayed()
        composeRule.onNodeWithText("Local profile").assertIsDisplayed()
    }

    @Test
    fun legalHubShowsDraftBanner() {
        composeRule.setContent {
            AppForgeTheme {
                LegalHubScreen(onOpenDocument = {}, onBack = {})
            }
        }
        composeRule.onNodeWithText("Terms of Use").assertIsDisplayed()
        composeRule.onNodeWithText("Privacy Policy").assertIsDisplayed()
        composeRule.onNodeWithText("Acceptable Use").assertIsDisplayed()
        // The hub shows "Draft" in the banner and in each document row; check the first.
        composeRule.onAllNodesWithText("Draft", substring = true).onFirst().assertIsDisplayed()
    }

    @Test
    fun aiAccountsShowsUnsupportedProviders() {
        composeRule.setContent {
            AppForgeTheme {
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
        }
        composeRule.onNodeWithText("ChatGPT").assertIsDisplayed()
        composeRule.onNodeWithText("OpenRouter").assertIsDisplayed()
        composeRule.onNodeWithText("Claude subscription login").assertIsDisplayed()
        composeRule.onNodeWithText("Cursor login / CLI").assertIsDisplayed()
    }

    @Test
    fun localProfileExplainsNoCloudAccount() {
        composeRule.setContent {
            AppForgeTheme {
                LocalProfileScreen(
                    profile = LocalProfile(),
                    onSaveName = {},
                    onToggleAppLock = {},
                    onBack = {}
                )
            }
        }
        composeRule.onNodeWithText("Local profile").assertIsDisplayed()
        composeRule.onNodeWithText("App lock").assertIsDisplayed()
    }

    @Test
    fun hostPermissionsShowRationales() {
        composeRule.setContent {
            AppForgeTheme {
                HostPermissionsScreen(onBack = {}, onRequestRuntime = {})
            }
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
            AppForgeTheme {
                PermissionReviewScreen(
                    result = result,
                    onApproveAndContinue = {},
                    onCancel = {}
                )
            }
        }
        composeRule.onNodeWithText("Permission review").assertIsDisplayed()
        composeRule.onNodeWithText("CAMERA").assertIsDisplayed()
        composeRule.onNodeWithText("INTERNET").assertIsDisplayed()
    }

    @Test
    fun keyBackupScreenWarnsAndOffersExportAndImport() {
        composeRule.setContent {
            AppForgeTheme {
                com.appforge.app.ui.settings.KeyBackupScreen(onBack = {})
            }
        }
        composeRule.onNodeWithText("Why this matters").assertIsDisplayed()
        composeRule.onNodeWithText("uninstalled", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Export backup…").assertExists()
        composeRule.onNodeWithText("Choose backup file…").assertExists()
    }
}
