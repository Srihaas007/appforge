package com.appforge.app.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.appforge.app.profile.LocalProfile
import com.appforge.app.ui.components.*
import com.appforge.app.ui.theme.AfTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalProfileScreen(
    profile: LocalProfile,
    onSaveName: (String?) -> Unit,
    onToggleAppLock: (Boolean) -> Unit,
    onBack: () -> Unit
) {
    val c = AfTheme.colors
    val s = AfTheme.spacing
    var showEditName by remember { mutableStateOf(false) }
    var name by remember(profile.displayName) {
        mutableStateOf(profile.displayName.orEmpty())
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AfBackIcon(onClick = onBack)
            Text("Local profile", style = AfTheme.typography.headline, color = c.textPrimary)
        }

        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = s.gutter),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "This is not an AppForge account. Nothing here is synced to a server.",
                style = AfTheme.typography.body,
                color = c.textSecondary
            )

            AfGroup {
                AfListRow(
                    title = "Display name",
                    subtitle = profile.displayName ?: "Not set — optional",
                    onClick = {
                        name = profile.displayName.orEmpty()
                        showEditName = true
                    }
                )
            }

            AfCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("App lock", style = AfTheme.typography.label, color = c.textPrimary)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Require biometric or device credential when opening AppForge. " +
                                "Uses your device unlock — AppForge never stores a password.",
                            style = AfTheme.typography.caption,
                            color = c.textSecondary
                        )
                    }
                    Switch(
                        checked = profile.appLockEnabled,
                        onCheckedChange = onToggleAppLock,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = c.onAccent,
                            checkedTrackColor = c.accent,
                            uncheckedThumbColor = c.textTertiary,
                            uncheckedTrackColor = c.border
                        )
                    )
                }
            }
        }
    }

    if (showEditName) {
        ModalBottomSheet(
            onDismissRequest = { showEditName = false },
            sheetState = sheetState,
            containerColor = c.surface
        ) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text("Edit name", style = AfTheme.typography.headline, color = c.textPrimary)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Display name") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = c.accent,
                        unfocusedBorderColor = c.border,
                        focusedTextColor = c.textPrimary,
                        unfocusedTextColor = c.textPrimary,
                        cursorColor = c.accent
                    )
                )
                Spacer(Modifier.height(16.dp))
                AfButton(
                    onClick = {
                        onSaveName(name.ifBlank { null })
                        showEditName = false
                    },
                    block = true
                ) {
                    Text("Save", color = c.onAccent)
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
