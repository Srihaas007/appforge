package com.appforge.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.appforge.app.permissions.AppForgePermissions
import com.appforge.app.profile.LocalProfile

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    profile: LocalProfile,
    onOpenLegal: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenAiAccounts: () -> Unit,
    onOpenHostPermissions: () -> Unit,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
        ) {
            ListItem(
                headlineContent = { Text("Local profile") },
                supportingContent = {
                    Text(
                        profile.displayName?.let { "Signed in locally as $it" }
                            ?: "Optional name and app lock — no cloud account"
                    )
                },
                trailingContent = {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                },
                modifier = Modifier.clickable(onClick = onOpenProfile)
            )
            HorizontalDivider()

            ListItem(
                headlineContent = { Text("AI accounts") },
                supportingContent = { Text("ChatGPT, OpenRouter, API keys") },
                trailingContent = {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                },
                modifier = Modifier.clickable(onClick = onOpenAiAccounts)
            )
            HorizontalDivider()

            ListItem(
                headlineContent = { Text("AppForge permissions") },
                supportingContent = { Text("Why AppForge asks for each permission") },
                trailingContent = {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                },
                modifier = Modifier.clickable(onClick = onOpenHostPermissions)
            )
            HorizontalDivider()

            ListItem(
                headlineContent = { Text("Legal") },
                supportingContent = { Text("Terms, Privacy, Acceptable Use (drafts)") },
                trailingContent = {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                },
                modifier = Modifier.clickable(onClick = onOpenLegal)
            )
            HorizontalDivider()

            Text(
                text = "AppForge is free and open source (Apache-2.0). No AppForge server. No mandatory account.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostPermissionsScreen(
    onBack: () -> Unit,
    onRequestRuntime: (List<String>) -> Unit
) {
    val permissions = AppForgePermissions.hostPermissions()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("AppForge permissions") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Each permission is explained in plain English before AppForge asks for it.",
                style = MaterialTheme.typography.bodyMedium
            )

            permissions.forEach { info ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(info.title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = info.riskLevel.name.lowercase().replaceFirstChar { it.uppercase() },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(info.rationale, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            val runtime = permissions.filter { it.requiresRuntimeRequest }.map { it.permission }
            if (runtime.isNotEmpty()) {
                Button(
                    onClick = { onRequestRuntime(runtime) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Review & request runtime permissions")
                }
            }
        }
    }
}
