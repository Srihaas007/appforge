package com.appforge.app.ui

import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.appforge.app.ai.provider.AuthCallbackBus
import com.appforge.app.ai.provider.AuthState
import com.appforge.app.ai.provider.ChatGptProvider
import com.appforge.app.ai.provider.OpenRouterProvider
import com.appforge.app.ai.provider.ProviderManager
import com.appforge.app.legal.LegalDocuments
import com.appforge.app.permissions.GeneratedAppPermissionReviewer
import com.appforge.app.profile.LocalProfileManager
import com.appforge.app.ui.accounts.AiAccountUiState
import com.appforge.app.ui.accounts.AiAccountsScreen
import com.appforge.app.ui.apps.AppDetailScreen
import com.appforge.app.ui.apps.AppsScreen
import com.appforge.app.ui.build.BuildPhase
import com.appforge.app.ui.build.BuildProgressScreen
import com.appforge.app.ui.build.BuildProgressUi
import com.appforge.app.ui.build.GenerationScreen
import com.appforge.app.ai.generation.CannedCodeGenModel
import com.appforge.app.ai.generation.CodeGenModel
import android.content.pm.ApplicationInfo
import com.appforge.app.ui.build.mapStageToPhase
import com.appforge.app.ui.consent.ConsentManager
import com.appforge.app.ui.home.HomeScreen
import com.appforge.app.ui.legal.LegalDocumentScreen
import com.appforge.app.ui.legal.LegalHubScreen
import com.appforge.app.ui.onboarding.OnboardingScreen
import com.appforge.app.ui.permissions.PermissionReviewScreen
import com.appforge.app.ui.profile.LocalProfileScreen
import com.appforge.app.ui.settings.HostPermissionsScreen
import com.appforge.app.ui.settings.NotificationsSettingsScreen
import com.appforge.app.ui.settings.SettingsScreen
import com.appforge.app.ui.theme.AfTheme
import com.appforge.app.ui.theme.ThemeMode
import com.appforge.app.ui.theme.ThemePreference
import com.appforge.app.ui.viewmodel.MainViewModel
import com.appforge.app.ui.viewmodel.UiState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

object Routes {
    const val ONBOARDING = "onboarding"
    const val HOME = "home"
    const val APPS = "apps"
    const val ACCOUNTS = "accounts"
    const val SETTINGS = "settings"
    const val LEGAL = "legal"
    const val LEGAL_DOC = "legal/{doc}"
    const val PROFILE = "profile"
    const val AI_ACCOUNTS = "ai_accounts"
    const val HOST_PERMISSIONS = "host_permissions"
    const val NOTIFICATIONS = "notifications"
    const val PERMISSION_REVIEW = "permission_review"
    const val APP_DETAIL = "app/{projectId}"
    const val BUILD = "build"
    const val GENERATE = "generate"
    const val GEN_LOG = "generation_log"
    const val AI_MODEL = "ai_model"
    const val KEY_BACKUP = "key_backup"
}

private data class TabItem(
    val route: String,
    val label: String,
    val icon: ImageVector
)

private val MAIN_TABS = listOf(
    TabItem(Routes.HOME, "Home", Icons.Default.Home),
    TabItem(Routes.APPS, "Apps", Icons.Default.Apps),
    TabItem(Routes.ACCOUNTS, "Accounts", Icons.Default.Key),
    TabItem(Routes.SETTINGS, "Settings", Icons.Default.Settings)
)

@Composable
fun AppRoot(
    themePreference: ThemePreference,
    themeMode: ThemeMode
) {
    val context = LocalContext.current
    val profileManager = remember { LocalProfileManager(context) }
    val consentManager = remember { ConsentManager(context) }
    val providerManager = remember { ProviderManager(context) }
    val profile by profileManager.profile.collectAsState(initial = profileManager.getProfile())

    val startDestination = if (profile.onboardingComplete) Routes.HOME else Routes.ONBOARDING
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()
    val vm: MainViewModel = viewModel()
    val uiState by vm.uiState.collectAsState()

    val chatgpt = remember { providerManager.getProvider("chatgpt") as? ChatGptProvider }
    val openRouter = remember { providerManager.getProvider("openrouter") as? OpenRouterProvider }

    val chatgptAuth by (chatgpt?.authState ?: flowOf(AuthState.NotAuthenticated))
        .collectAsState(initial = AuthState.NotAuthenticated)
    val openRouterAuth by (openRouter?.authState ?: flowOf(AuthState.NotAuthenticated))
        .collectAsState(initial = AuthState.NotAuthenticated)

    val aiConnected = chatgptAuth is AuthState.Authenticated ||
        openRouterAuth is AuthState.Authenticated

    // The connected provider that writes the code (ChatGPT first, then OpenRouter).
    val codeGenModel: CodeGenModel? = when {
        chatgptAuth is AuthState.Authenticated -> chatgpt
        openRouterAuth is AuthState.Authenticated -> openRouter
        else -> null
    }
    val pipeline by vm.pipeline.collectAsState()

    // Android 13+: ask for notifications when the user starts a generation, so the background
    // progress / "ready to install" notifications can show. Generation works either way.
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted -> com.appforge.app.ai.generation.GenLog.i("POST_NOTIFICATIONS granted=$granted") }
    val askForNotifications: () -> Unit = {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    var pendingReview by remember {
        mutableStateOf<GeneratedAppPermissionReviewer.ReviewResult?>(null)
    }
    var selectedProjectId by remember { mutableStateOf<String?>(null) }
    var debugPrefill by remember { mutableStateOf<String?>(null) }
    var buildLog by remember { mutableStateOf(listOf<String>()) }

    val handledCallbacks = remember { mutableSetOf<String>() }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, openRouter, chatgpt) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                Log.i("AppForge-Auth", "ON_RESUME — refreshing auth from storage")
                openRouter?.refreshAuthStateFromStorage()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(openRouter, chatgpt) {
        // A deep link can arrive on a cold start before NavHost has set its graph; navigating then
        // throws ("Navigation graph has not been set"). Wait for the first back-stack entry.
        navController.currentBackStackEntryFlow.first()
        AuthCallbackBus.events.collect { uri ->
            val key = "${uri.host}${uri.path}-${uri.query}"
            if (key in handledCallbacks) return@collect
            handledCallbacks.add(key)
            Log.i("AppForge-Auth", "AppRoot handling auth deep link host=${uri.host} path=${uri.path}")
            when (uri.host) {
                "debug" -> when (uri.path) {
                    "/permissions" -> {
                        pendingReview = GeneratedAppPermissionReviewer().reviewManifestText(
                            """
                            <manifest>
                              <uses-permission android:name="android.permission.INTERNET"/>
                              <uses-permission android:name="android.permission.CAMERA"/>
                              <uses-permission android:name="android.permission.RECORD_AUDIO"/>
                            </manifest>
                            """.trimIndent()
                        )
                        navController.navigate(Routes.PERMISSION_REVIEW) { launchSingleTop = true }
                    }
                    "/build" -> {
                        buildLog = listOf(
                            "Planning app structure…",
                            "Writing MainActivity.java…",
                            "Compiling with ECJ…",
                            "Fixing errors · attempt 1 of 5",
                            "Packaging APK…",
                            "Signing…"
                        )
                        navController.navigate(Routes.BUILD) { launchSingleTop = true }
                    }
                    "/prefill" -> {
                        // DEBUG BUILDS ONLY (test tooling): opens an app's detail screen with the
                        // "Change this app" text filled in (adb can't type non-ASCII text). Nothing is sent.
                        val debuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
                        val pid = uri.getQueryParameter("project")
                        if (debuggable && pid != null) {
                            debugPrefill = uri.getQueryParameter("text")
                            navController.navigate("app/$pid") { launchSingleTop = true }
                        }
                    }
                    "/sample-generate" -> {
                        // DEBUG BUILDS ONLY: runs the real validate -> write -> on-device build ->
                        // install pipeline with a canned model reply from src/debug/assets.
                        // No AI is called. Release builds ignore this link and ship no sample assets.
                        val debuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
                        if (debuggable) {
                            val broken = uri.getQueryParameter("broken") == "1"
                            val replies = runCatching {
                                val names = if (broken) listOf("debug/sample_app_broken.json", "debug/sample_app.json")
                                            else listOf("debug/sample_app.json")
                                names.map { n -> context.assets.open(n).bufferedReader().use { it.readText() } }
                            }.getOrNull()
                            if (replies != null) {
                                vm.startGeneration(
                                    uri.getQueryParameter("prompt") ?: "Debug sample: a tip calculator",
                                    CannedCodeGenModel(replies)
                                )
                                navController.navigate(Routes.GENERATE) { launchSingleTop = true }
                            } else {
                                Log.w("AppForge", "Debug sample assets missing")
                            }
                        }
                    }
                    "/keys" -> navController.navigate(Routes.KEY_BACKUP) { launchSingleTop = true }
                    "/app" -> {
                        // Ensure a demo project exists then open detail
                        val projects = (vm.uiState.value as? UiState.ProjectList)?.projects
                        val id = projects?.firstOrNull()?.id
                        if (id != null) {
                            selectedProjectId = id
                            navController.navigate("app/$id") { launchSingleTop = true }
                        } else {
                            vm.createProject("Demo Notes", "com.appforge.generated.demonotes")
                            scope.launch {
                                kotlinx.coroutines.delay(800)
                                val created = (vm.uiState.value as? UiState.ProjectList)
                                    ?.projects?.firstOrNull()?.id
                                if (created != null) {
                                    selectedProjectId = created
                                    navController.navigate("app/$created") { launchSingleTop = true }
                                }
                            }
                        }
                    }
                    else -> Unit
                }
                else -> {
                    navController.navigate(Routes.AI_ACCOUNTS) { launchSingleTop = true }
                    if (uri.host == "openrouter" && openRouter?.hasPendingExchange() == true &&
                        uri.path == "/callback"
                    ) {
                        scope.launch { openRouter?.handleCallback(uri) }
                    }
                }
            }
        }
    }

    // Auto-navigate to build progress when a build starts
    LaunchedEffect(uiState) {
        if (uiState is UiState.Building) {
            val stage = (uiState as UiState.Building).stage
            buildLog = buildLog + stage
            val route = navController.currentBackStackEntry?.destination?.route
            if (route != Routes.BUILD) {
                navController.navigate(Routes.BUILD) { launchSingleTop = true }
            }
        }
    }

    val backStack by navController.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val showBottomBar = route in MAIN_TABS.map { it.route }

    Scaffold(
        containerColor = AfTheme.colors.background,
        bottomBar = {
            if (showBottomBar) {
                FrostedBottomNav(
                    selectedRoute = route,
                    onSelect = { tab ->
                        navController.navigate(tab) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                )
            }
        }
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = startDestination,
            modifier = Modifier.fillMaxSize()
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
                HomeScreen(
                    uiState = uiState,
                    displayName = profile.displayName,
                    aiConnected = aiConnected,
                    onOpenAiAccounts = { navController.navigate(Routes.AI_ACCOUNTS) },
                    onBuildPrompt = { prompt ->
                        if (codeGenModel == null) {
                            navController.navigate(Routes.AI_ACCOUNTS)
                        } else {
                            vm.startGeneration(prompt, codeGenModel)
                            askForNotifications()
                            navController.navigate(Routes.GENERATE) { launchSingleTop = true }
                        }
                    },
                    onBuildWithOptions = { prompt, name, icon, images ->
                        if (codeGenModel == null) {
                            navController.navigate(Routes.AI_ACCOUNTS)
                        } else {
                            vm.startGeneration(prompt, codeGenModel, name, icon, images)
                            askForNotifications()
                            navController.navigate(Routes.GENERATE) { launchSingleTop = true }
                        }
                    },
                    onOpenProject = { id ->
                        selectedProjectId = id
                        navController.navigate("app/$id")
                    },
                    onInstallProject = vm::installProject,
                    onLaunchProject = vm::launchApp,
                    onArchiveProject = vm::archiveProject,
                    contentPadding = padding
                )
            }

            composable(Routes.APPS) {
                AppsScreen(
                    uiState = uiState,
                    onOpenProject = { id ->
                        selectedProjectId = id
                        navController.navigate("app/$id")
                    },
                    onInstallProject = vm::installProject,
                    onLaunchProject = vm::launchApp,
                    onArchiveProject = vm::archiveProject,
                    contentPadding = padding
                )
            }

            composable(Routes.ACCOUNTS) {
                AiAccountsScreen(
                    state = AiAccountUiState(
                        chatgptState = chatgptAuth,
                        openRouterState = openRouterAuth
                    ),
                    onSignInChatGpt = {
                        chatgpt?.let { provider ->
                            scope.launch {
                                provider.signIn { uri ->
                                    CustomTabsIntent.Builder().build().launchUrl(context, uri)
                                }
                            }
                        }
                    },
                    onSignOutChatGpt = { scope.launch { chatgpt?.signOut() } },
                    onRetryChatGpt = {
                        chatgpt?.let { p -> scope.launch { p.retryPendingExchange() } }
                    },
                    onSignInOpenRouter = {
                        openRouter?.let { provider ->
                            scope.launch {
                                provider.signIn { uri ->
                                    CustomTabsIntent.Builder().build().launchUrl(context, uri)
                                }
                            }
                        }
                    },
                    onSignOutOpenRouter = { scope.launch { openRouter?.signOut() } },
                    onRetryOpenRouter = {
                        openRouter?.let { p -> scope.launch { p.retryPendingExchange() } }
                    },
                    onSaveOpenRouterApiKey = { key ->
                        scope.launch { openRouter?.setApiKey(key) }
                    },
                    onBack = { navController.navigate(Routes.HOME) },
                    contentPadding = padding
                )
            }

            composable(Routes.SETTINGS) {
                SettingsScreen(
                    profile = profile,
                    themeMode = themeMode,
                    onThemeModeChange = themePreference::setMode,
                    onOpenLegal = { navController.navigate(Routes.LEGAL) },
                    onOpenProfile = { navController.navigate(Routes.PROFILE) },
                    onOpenAiAccounts = { navController.navigate(Routes.AI_ACCOUNTS) },
                    onOpenHostPermissions = { navController.navigate(Routes.HOST_PERMISSIONS) },
                    onOpenNotifications = { navController.navigate(Routes.NOTIFICATIONS) },
                    onOpenGenerationLog = { navController.navigate(Routes.GEN_LOG) },
                    contentPadding = padding,
                    onOpenAiModel = { navController.navigate(Routes.AI_MODEL) },
                    onOpenKeyBackup = { navController.navigate(Routes.KEY_BACKUP) }
                )
            }

            composable(Routes.KEY_BACKUP) {
                com.appforge.app.ui.settings.KeyBackupScreen(onBack = { navController.popBackStack() })
            }

            composable(Routes.AI_MODEL) {
                com.appforge.app.ui.settings.AiModelScreen(
                    chatGpt = chatgpt?.takeIf { chatgptAuth is AuthState.Authenticated },
                    openRouterModel = openRouter?.takeIf { openRouterAuth is AuthState.Authenticated }?.getModel(),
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
                LegalDocumentScreen(document = doc, onBack = { navController.popBackStack() })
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
                            scope.launch {
                                provider.signIn { uri ->
                                    CustomTabsIntent.Builder().build().launchUrl(context, uri)
                                }
                            }
                        }
                    },
                    onSignOutChatGpt = { scope.launch { chatgpt?.signOut() } },
                    onRetryChatGpt = {
                        chatgpt?.let { p -> scope.launch { p.retryPendingExchange() } }
                    },
                    onSignInOpenRouter = {
                        openRouter?.let { provider ->
                            scope.launch {
                                provider.signIn { uri ->
                                    CustomTabsIntent.Builder().build().launchUrl(context, uri)
                                }
                            }
                        }
                    },
                    onSignOutOpenRouter = { scope.launch { openRouter?.signOut() } },
                    onRetryOpenRouter = {
                        openRouter?.let { p -> scope.launch { p.retryPendingExchange() } }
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

            composable(Routes.GEN_LOG) {
                com.appforge.app.ui.settings.GenerationLogScreen(onBack = { navController.popBackStack() })
            }

            composable(Routes.NOTIFICATIONS) {
                NotificationsSettingsScreen(onBack = { navController.popBackStack() })
            }

            composable(Routes.PERMISSION_REVIEW) {
                val review = pendingReview ?: GeneratedAppPermissionReviewer().reviewManifestText(
                    """
                    <manifest>
                      <uses-permission android:name="android.permission.INTERNET"/>
                      <uses-permission android:name="android.permission.CAMERA"/>
                      <uses-permission android:name="android.permission.RECORD_AUDIO"/>
                    </manifest>
                    """.trimIndent()
                )
                PermissionReviewScreen(
                    result = review,
                    onApproveAndContinue = { navController.popBackStack() },
                    onCancel = { navController.popBackStack() }
                )
            }

            composable(
                route = Routes.APP_DETAIL,
                arguments = listOf(navArgument("projectId") { type = NavType.StringType })
            ) { entry ->
                val id = entry.arguments?.getString("projectId").orEmpty()
                val project = when (val st = uiState) {
                    is UiState.ProjectList -> st.projects.find { it.id == id }
                    else -> null
                }
                if (project == null) {
                    LaunchedEffect(Unit) { navController.popBackStack() }
                } else {
                    AppDetailScreen(
                        project = project,
                        onInstall = { vm.installProject(project.id) },
                        onUpdate = {
                            vm.rebuild(project.id)
                            navController.navigate(Routes.GENERATE) { launchSingleTop = true }
                        },
                        onOpen = { vm.launchApp(project.packageName) },
                        onBuild = {
                            if (!aiConnected) navController.navigate(Routes.AI_ACCOUNTS)
                            else {
                                buildLog = emptyList()
                                vm.buildProject(project.id)
                            }
                        },
                        onReviewPermissions = {
                            // The permissions this app's manifest REALLY declares (app.json → manifest).
                            val perms = project.permissions.mapNotNull { com.appforge.app.ai.generation.GenerationContract.ALLOWED_PERMISSIONS[it] }
                            pendingReview = GeneratedAppPermissionReviewer().reviewManifestText(
                                "<manifest>\n" + perms.joinToString("") { "  <uses-permission android:name=\"$it\"/>\n" } + "</manifest>"
                            )
                            navController.navigate(Routes.PERMISSION_REVIEW)
                        },
                        onChangeWithImages = { request, images ->
                            if (codeGenModel == null) navController.navigate(Routes.AI_ACCOUNTS)
                            else {
                                vm.startChange(project.id, request, codeGenModel, images)
                                askForNotifications()
                                navController.navigate(Routes.GENERATE) { launchSingleTop = true }
                            }
                        },
                        onSetIdentity = { name, icon, auto -> vm.setAppIdentity(project.id, name, icon, auto) },
                        onResumePlan = {
                            if (codeGenModel == null) navController.navigate(Routes.AI_ACCOUNTS)
                            else {
                                vm.resumePlan(project.id, codeGenModel)
                                askForNotifications()
                                navController.navigate(Routes.GENERATE) { launchSingleTop = true }
                            }
                        },
                        onDiscardPlan = { vm.discardPlan(project.id) },
                        prefill = debugPrefill,
                        onPrefillUsed = { debugPrefill = null },
                        onBack = { navController.popBackStack() },
                        onChange = { request ->
                            if (codeGenModel == null) navController.navigate(Routes.AI_ACCOUNTS)
                            else {
                                vm.startChange(project.id, request, codeGenModel)
                                askForNotifications()
                                navController.navigate(Routes.GENERATE) { launchSingleTop = true }
                            }
                        },
                        onRevert = { v ->
                            vm.revertTo(project.id, v)
                            askForNotifications()
                            navController.navigate(Routes.GENERATE) { launchSingleTop = true }
                        },
                        aiConnected = aiConnected,
                        busy = pipeline?.let { !com.appforge.app.ui.viewmodel.GenerationRunner.isTerminal(it) } == true
                    )
                }
            }

            composable(Routes.GENERATE) {
                val st = pipeline
                if (st == null) {
                    LaunchedEffect(Unit) { navController.popBackStack() }
                } else {
                    GenerationScreen(
                        state = st,
                        onBack = { navController.popBackStack() },
                        onFixWithAi = vm::fixWithAi,
                        onRetry = vm::retryGeneration,
                        onSignIn = { navController.navigate(Routes.AI_ACCOUNTS) },
                        onInstall = vm::installGenerated,
                        onDone = {
                            vm.dismissPipeline()
                            navController.popBackStack()
                        }
                    )
                }
            }

            composable(Routes.BUILD) {
                val building = uiState as? UiState.Building
                val progressUi = when {
                    building != null -> BuildProgressUi(
                        projectName = building.projectName,
                        phase = mapStageToPhase(building.stage),
                        progress = building.progress,
                        fixAttempt = if (mapStageToPhase(building.stage) == BuildPhase.FIXING) 1 else 0,
                        logLines = buildLog,
                        done = false,
                        failed = false
                    )
                    buildLog.isNotEmpty() -> BuildProgressUi(
                        projectName = "Demo Notes",
                        phase = BuildPhase.FIXING,
                        progress = 0.55f,
                        fixAttempt = 1,
                        logLines = buildLog,
                        done = false,
                        failed = false
                    )
                    else -> {
                        val failed = uiState as? UiState.Error
                        BuildProgressUi(
                            projectName = "App",
                            phase = BuildPhase.SIGNING,
                            progress = 1f,
                            logLines = buildLog,
                            done = failed == null,
                            failed = failed != null,
                            errorMessage = failed?.message
                        )
                    }
                }
                BuildProgressScreen(
                    state = progressUi,
                    onBack = { navController.popBackStack() },
                    onDone = {
                        vm.loadProjects()
                        navController.popBackStack()
                    }
                )
            }
        }
    }
}

@Composable
private fun FrostedBottomNav(
    selectedRoute: String?,
    onSelect: (String) -> Unit
) {
    val c = AfTheme.colors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
    ) {
        // Soft blur plate behind the bar (best-effort; solid frosted tint always applies)
        Box(
            modifier = Modifier
                .matchParentSize()
                .blur(20.dp)
                .background(c.navSurface)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(AfTheme.shapes.lg)
                .background(c.navSurface)
                .border(1.dp, c.border.copy(alpha = 0.5f), AfTheme.shapes.lg)
                .padding(horizontal = 8.dp, vertical = 8.dp)
                .padding(bottom = 2.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            MAIN_TABS.forEach { tab ->
                val selected = selectedRoute == tab.route
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(AfTheme.shapes.md)
                        .clickable { onSelect(tab.route) }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        tab.icon,
                        contentDescription = tab.label,
                        tint = if (selected) c.accent else c.textTertiary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        tab.label,
                        style = AfTheme.typography.caption,
                        color = if (selected) c.accent else c.textTertiary
                    )
                }
            }
        }
    }
}
