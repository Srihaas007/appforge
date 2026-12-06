package com.appforge.app.ui.settings

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.appforge.app.permissions.AppForgePermissions
import com.appforge.app.permissions.PermissionStatus
import com.appforge.app.profile.LocalProfile
import com.appforge.app.ui.components.*
import com.appforge.app.ui.theme.AfTheme
import com.appforge.app.ui.theme.ThemeMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    profile: LocalProfile,
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    onOpenLegal: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenAiAccounts: () -> Unit,
    onOpenHostPermissions: () -> Unit,
    onOpenNotifications: () -> Unit = {},
    onOpenGenerationLog: () -> Unit = {},
    contentPadding: PaddingValues = PaddingValues(),
    onOpenAiModel: () -> Unit = {},
    onOpenKeyBackup: () -> Unit = {}
) {
    val c = AfTheme.colors
    val s = AfTheme.spacing
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
            .nestedScroll(scroll.nestedScrollConnection)
            .padding(contentPadding)
    ) {
        AfCollapsingTopBar(title = "Settings", scrollBehavior = scroll)

        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = s.gutter)
        ) {
            AfSectionTitle("Profile")
            AfGroup {
                AfListRow(
                    title = "Local profile",
                    subtitle = profile.displayName?.let { "Signed in locally as $it" }
                        ?: "Optional name and app lock — no cloud account",
                    onClick = onOpenProfile
                )
            }

            Spacer(Modifier.height(12.dp))
            AfSectionTitle("Accounts & access")
            AfGroup {
                AfListRow(
                    title = "AI accounts",
                    subtitle = "ChatGPT, OpenRouter, API keys",
                    onClick = onOpenAiAccounts
                )
                AfListRow(
                    title = "AI model",
                    subtitle = "Auto (by app complexity) or pin a model",
                    onClick = onOpenAiModel
                )
                AfListRow(
                    title = "AppForge permissions",
                    subtitle = "Why AppForge asks — live granted state",
                    onClick = onOpenHostPermissions
                )
                AfListRow(
                    title = "Notifications",
                    subtitle = "Build progress and install-ready alerts",
                    onClick = onOpenNotifications
                )
                AfListRow(
                    title = "Generation log",
                    subtitle = "Step-by-step log of app generation · copy for support",
                    onClick = onOpenGenerationLog
                )
            }

            Spacer(Modifier.height(12.dp))
            AfSectionTitle("Your apps")
            AfGroup {
                AfListRow(
                    title = "Signing keys backup",
                    subtitle = "Without a backup, uninstalling AppForge means your apps can't be updated",
                    onClick = onOpenKeyBackup
                )
            }

            Spacer(Modifier.height(12.dp))
            AfSectionTitle("Appearance")
            AfGroup {
                ThemeMode.entries.forEach { mode ->
                    AfListRow(
                        title = when (mode) {
                            ThemeMode.SYSTEM -> "System"
                            ThemeMode.LIGHT -> "Light"
                            ThemeMode.DARK -> "Dark"
                        },
                        subtitle = if (themeMode == mode) "Selected" else null,
                        trailing = {
                            if (themeMode == mode) {
                                AfBadge("On", AfBadgeTone.Accent)
                            }
                        },
                        onClick = { onThemeModeChange(mode) }
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            AfSectionTitle("Legal")
            AfGroup {
                AfListRow(
                    title = "Legal",
                    subtitle = "Terms, Privacy, Acceptable Use (drafts)",
                    onClick = onOpenLegal
                )
            }

            Spacer(Modifier.height(16.dp))
            Text(
                "AppForge is free for non-commercial use (Business Source License 1.1). No AppForge server. No mandatory account.",
                style = AfTheme.typography.caption,
                color = c.textTertiary,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
            )
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
fun HostPermissionsScreen(
    onBack: () -> Unit,
    onRequestRuntime: (List<String>) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var refreshTick by remember { mutableIntStateOf(0) }
    val c = AfTheme.colors
    val s = AfTheme.spacing

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val statuses = remember(refreshTick) {
        AppForgePermissions.hostPermissions().map { info ->
            info to PermissionStatus.isRuntimeGranted(context, info.permission)
        }
    }
    val needing = remember(refreshTick) {
        PermissionStatus.needingUserAction(context)
    }
    var showNotifRationale by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            AfBackIcon(onClick = onBack)
            Text("AppForge permissions", style = AfTheme.typography.headline, color = c.textPrimary)
        }

        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = s.gutter)
        ) {
            Text(
                "Granted state is read from Android each time you open this screen.",
                style = AfTheme.typography.body,
                color = c.textSecondary
            )
            Spacer(Modifier.height(12.dp))

            statuses.forEach { (info, granted) ->
                AfCard(modifier = Modifier.padding(bottom = 10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(info.title, style = AfTheme.typography.label, color = c.textPrimary)
                        AfBadge(
                            if (granted) "Granted" else "Not granted",
                            if (granted) AfBadgeTone.Success else AfBadgeTone.Warning,
                            dot = true
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(info.rationale, style = AfTheme.typography.caption, color = c.textSecondary)
                }
            }

            val runtimeNeeded = needing
                .filter { it.requiresRuntimeRequest }
                .map { it.permission }
                .distinct()

            if (runtimeNeeded.isNotEmpty()) {
                AfButton(
                    onClick = {
                        if (Manifest.permission.POST_NOTIFICATIONS in runtimeNeeded) {
                            showNotifRationale = true
                        } else {
                            onRequestRuntime(runtimeNeeded)
                        }
                    },
                    block = true
                ) {
                    Text("Request missing permissions", color = c.onAccent)
                }
            } else {
                Text(
                    "All runtime permissions that AppForge needs are granted.",
                    style = AfTheme.typography.caption,
                    color = c.success
                )
            }

            val installNeeded = needing.any {
                it.permission == "android.permission.REQUEST_INSTALL_PACKAGES"
            }
            if (installNeeded && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Spacer(Modifier.height(8.dp))
                AfButton(
                    onClick = {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:${context.packageName}")
                        )
                        context.startActivity(intent)
                    },
                    variant = AfButtonVariant.Secondary,
                    block = true
                ) {
                    Text("Open install-permission settings", color = c.textPrimary)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showNotifRationale) {
        AlertDialog(
            onDismissRequest = { showNotifRationale = false },
            title = { Text("Allow notifications?") },
            text = {
                Text(
                    "AppForge uses notifications to show build progress, completion, failures, " +
                        "and when an APK is ready to install."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showNotifRationale = false
                    val stillNeeded = PermissionStatus.needingUserAction(context)
                        .filter { it.requiresRuntimeRequest }
                        .map { it.permission }
                        .distinct()
                    if (stillNeeded.isNotEmpty()) onRequestRuntime(stillNeeded)
                }) { Text("Continue") }
            },
            dismissButton = {
                TextButton(onClick = { showNotifRationale = false }) { Text("Not now") }
            }
        )
    }
}

@Composable
fun NotificationsSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val c = AfTheme.colors
    val s = AfTheme.spacing
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = s.gutter)
    ) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            AfBackIcon(onClick = onBack)
            Text("Notifications", style = AfTheme.typography.headline, color = c.textPrimary)
        }
        Spacer(Modifier.height(12.dp))
        AfCard {
            Text(
                "Build progress, completion, failures, and install-ready alerts use the system notification channel.",
                style = AfTheme.typography.body,
                color = c.textSecondary
            )
            Spacer(Modifier.height(14.dp))
            AfButton(
                onClick = {
                    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    }
                    context.startActivity(intent)
                },
                block = true
            ) {
                Text("Open system notification settings", color = c.onAccent)
            }
        }
    }
}
