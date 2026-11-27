package com.appforge.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.appforge.app.ai.provider.AuthState
import com.appforge.app.ai.provider.ChatGptProvider
import com.appforge.app.ai.provider.OpenRouterProvider
import com.appforge.app.ai.provider.ProviderManager
import com.appforge.app.legal.LegalDocuments
import com.appforge.app.permissions.GeneratedAppPermissionReviewer
import com.appforge.app.profile.LocalProfileManager
import com.appforge.app.ui.accounts.AiAccountUiState
import com.appforge.app.ui.accounts.AiAccountsScreen
import com.appforge.app.ui.consent.ConsentManager
import com.appforge.app.ui.legal.LegalDocumentScreen
import com.appforge.app.ui.legal.LegalHubScreen
import com.appforge.app.ui.onboarding.OnboardingScreen
import com.appforge.app.ui.permissions.PermissionReviewScreen
import com.appforge.app.ui.profile.LocalProfileScreen
import com.appforge.app.ui.settings.HostPermissionsScreen
import com.appforge.app.ui.settings.SettingsScreen
import com.appforge.app.ui.viewmodel.MainViewModel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

object Routes {
    const val ONBOARDING = "onboarding"
    const val HOME = "home"
    const val SETTINGS = "settings"
    const val LEGAL = "legal"
    const val LEGAL_DOC = "legal/{doc}"
    const val PROFILE = "profile"
    const val AI_ACCOUNTS = "ai_accounts"
    const val HOST_PERMISSIONS = "host_permissions"
    const val PERMISSION_REVIEW = "permission_review"
}

@Composable
fun AppRoot() {
    val context = LocalContext.current
    val profileManager = remember { LocalProfileManager(context) }
    val consentManager = remember { ConsentManager(context) }
    val providerManager = remember { ProviderManager(context) }
    val profile by profileManager.profile.collectAsState(initial = profileManager.getProfile())

    val startDestination = if (profile.onboardingComplete) Routes.HOME else Routes.ONBOARDING
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()

    val chatgpt = remember { providerManager.getProvider("chatgpt") as? ChatGptProvider }
    val openRouter = remember { providerManager.getProvider("openrouter") as? OpenRouterProvider }

    val chatgptAuth by (chatgpt?.authState ?: flowOf(AuthState.NotAuthenticated))
        .collectAsState(initial = AuthState.NotAuthenticated)
    val openRouterAuth by (openRouter?.authState ?: flowOf(AuthState.NotAuthenticated))
        .collectAsState(initial = AuthState.NotAuthenticated)

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { /* results handled by system; UI already showed rationales */ }

    // Demo permission review state for Settings demo / build gate
    var pendingReview by remember {
        mutableStateOf<GeneratedAppPermissionReviewer.ReviewResult?>(null)
    }

    Scaffold(
        bottomBar = {
            val backStack by navController.currentBackStackEntryAsState()
            val route = backStack?.destination?.route
            if (route == Routes.HOME || route == Routes.SETTINGS) {
                NavigationBar {
                    NavigationBarItem(
                        selected = route == Routes.HOME,
                        onClick = {
                            navController.navigate(Routes.HOME) {
                                popUpTo(Routes.HOME) { inclusive = true }
                            }
                        },
                        icon = { Icon(Icons.Default.Home, contentDescription = "Projects") },
                        label = { Text("Projects") }
                    )
                    NavigationBarItem(
                        selected = route == Routes.SETTINGS,
                        onClick = { navController.navigate(Routes.SETTINGS) },
                        icon = { Icon(Icons.Default.Settings, contentDescription = "Settings") },
                        label = { Text("Settings") }
                    )
                }
            }
        }
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = startDestination,
            modifier = Modifier.padding(padding)
        ) {
            composable(Routes.ONBOARDING) {
                OnboardingScreen(
                    onComplete = { name, _ ->
                        profileManager.setDisplayName(name)
                        consentManager.acceptAll(includeAge = true)
                        profileManager.setOnboardingComplete(true)
                        navController.navigate(Routes.HOME) {
                            popUpTo(Routes.ONBOARDING) { inclusive = true }
                        }
                    },
                    onOpenDocument = { doc ->
                        navController.navigate("legal/${doc.name}")
                    }
                )
            }

            composable(Routes.HOME) {
                val vm: MainViewModel = viewModel()
                AppForgeApp(
                    viewModel = vm,
                    onOpenPermissionReview = { manifestXml ->
                        pendingReview = GeneratedAppPermissionReviewer().reviewManifestText(manifestXml)
                        navController.navigate(Routes.PERMISSION_REVIEW)
                    }
                )
            }

            composable(Routes.SETTINGS) {
                SettingsScreen(
                    profile = profile,
                    onOpenLegal = { navController.navigate(Routes.LEGAL) },
                    onOpenProfile = { navController.navigate(Routes.PROFILE) },
                    onOpenAiAccounts = { navController.navigate(Routes.AI_ACCOUNTS) },
                    onOpenHostPermissions = { navController.navigate(Routes.HOST_PERMISSIONS) },
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.LEGAL) {
                LegalHubScreen(
                    onOpenDocument = { doc -> navController.navigate("legal/${doc.name}") },
                    onBack = { navController.popBackStack() }
                )
            }

            composable(
                route = Routes.LEGAL_DOC,
                arguments = listOf(navArgument("doc") { type = NavType.StringType })
            ) { entry ->
                val name = entry.arguments?.getString("doc") ?: LegalDocuments.Document.TERMS.name
                val doc = runCatching { LegalDocuments.Document.valueOf(name) }
                    .getOrDefault(LegalDocuments.Document.TERMS)
                LegalDocumentScreen(
                    document = doc,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.PROFILE) {
                LocalProfileScreen(
                    profile = profile,
                    onSaveName = { profileManager.setDisplayName(it) },
                    onToggleAppLock = { profileManager.setAppLockEnabled(it) },
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.AI_ACCOUNTS) {
                AiAccountsScreen(
                    state = AiAccountUiState(
                        chatgptState = chatgptAuth,
                        openRouterState = openRouterAuth
                    ),
                    onSignInChatGpt = {
                        chatgpt?.let { provider ->
                            val uri = provider.startSignIn()
                            CustomTabsIntent.Builder().build().launchUrl(context, uri)
                        }
                    },
                    onSignOutChatGpt = {
                        scope.launch { chatgpt?.signOut() }
                    },
                    onSignInOpenRouter = {
                        openRouter?.let { provider ->
                            val uri = provider.startSignIn()
                            CustomTabsIntent.Builder().build().launchUrl(context, uri)
                        }
                    },
                    onSignOutOpenRouter = {
                        scope.launch { openRouter?.signOut() }
                    },
                    onSaveOpenRouterApiKey = { key ->
                        scope.launch { openRouter?.setApiKey(key) }
                    },
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.HOST_PERMISSIONS) {
                HostPermissionsScreen(
                    onBack = { navController.popBackStack() },
                    onRequestRuntime = { perms ->
                        permissionLauncher.launch(perms.toTypedArray())
                    }
                )
            }

            composable(Routes.PERMISSION_REVIEW) {
                val review = pendingReview ?: GeneratedAppPermissionReviewer().reviewManifestText(
                    """
                    <manifest>
                      <uses-permission android:name="android.permission.INTERNET"/>
                      <uses-permission android:name="android.permission.CAMERA"/>
                    </manifest>
                    """.trimIndent()
                )
                PermissionReviewScreen(
                    result = review,
                    onApproveAndContinue = {
                        navController.popBackStack()
                    },
                    onCancel = { navController.popBackStack() }
                )
            }
        }
    }
}
