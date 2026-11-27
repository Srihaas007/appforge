package com.appforge.app.ui.profile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.appforge.app.profile.LocalProfile

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalProfileScreen(
    profile: LocalProfile,
    onSaveName: (String?) -> Unit,
    onToggleAppLock: (Boolean) -> Unit,
    onBack: () -> Unit
) {
    var name by remember(profile.displayName) {
        mutableStateOf(profile.displayName.orEmpty())
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Local profile") },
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
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "This is not an AppForge account. Nothing here is synced to a server. " +
                    "See docs/decisions/cloud-accounts.md for why cloud accounts are out of scope.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Display name") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                supportingText = { Text("Optional. Stored only on this device.") }
            )

            Button(
                onClick = { onSaveName(name.ifBlank { null }) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Save name")
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("App lock", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Require biometric or device credential when opening AppForge. " +
                            "Uses your device unlock — AppForge never stores a password.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Switch(
                    checked = profile.appLockEnabled,
                    onCheckedChange = onToggleAppLock
                )
            }
        }
    }
}
