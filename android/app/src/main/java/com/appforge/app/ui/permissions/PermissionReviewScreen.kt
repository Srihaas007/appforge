package com.appforge.app.ui.permissions

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.appforge.app.permissions.GeneratedAppPermissionReviewer
import com.appforge.app.permissions.GeneratedAppPermissionReviewer.RiskLevel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PermissionReviewScreen(
    result: GeneratedAppPermissionReviewer.ReviewResult,
    onApproveAndContinue: (approvedPermissions: Set<String>) -> Unit,
    onCancel: () -> Unit
) {
    val approved = remember {
        mutableStateMapOf<String, Boolean>().apply {
            result.permissions
                .filter { it.riskLevel == RiskLevel.NORMAL }
                .forEach { put(it.name, true) }
        }
    }

    val canProceed = remember(approved.toMap(), result) {
        !result.hasBlocked && result.permissions
            .filter { it.riskLevel == RiskLevel.DANGEROUS || it.riskLevel == RiskLevel.SPECIAL }
            .all { approved[it.name] == true }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Permission review") },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier.weight(1f)
                    ) { Text("Cancel") }
                    Button(
                        onClick = {
                            onApproveAndContinue(
                                approved.filterValues { it }.keys.toSet()
                            )
                        },
                        enabled = canProceed,
                        modifier = Modifier.weight(1f)
                    ) { Text("Approve & continue") }
                }
            }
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
                text = "Review every permission in this generated app before build or install. " +
                    "Dangerous and special permissions require your explicit approval.",
                style = MaterialTheme.typography.bodyMedium
            )

            if (result.hasBlocked) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.medium
                ) {
                    Text(
                        text = "This app requests blocked permissions and cannot be built until they are removed.",
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            if (result.permissions.isEmpty()) {
                Text("No permissions declared in the manifest.")
            }

            result.permissions.forEach { perm ->
                PermissionRow(
                    permission = perm,
                    checked = approved[perm.name] == true,
                    onCheckedChange = { checked ->
                        if (perm.riskLevel != RiskLevel.NORMAL &&
                            perm.riskLevel != RiskLevel.BLOCKED
                        ) {
                            approved[perm.name] = checked
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun PermissionRow(
    permission: GeneratedAppPermissionReviewer.ManifestPermission,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = riskLabel(permission.riskLevel),
                    style = MaterialTheme.typography.labelMedium,
                    color = riskColor(permission.riskLevel),
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                if (permission.riskLevel == RiskLevel.DANGEROUS ||
                    permission.riskLevel == RiskLevel.SPECIAL
                ) {
                    Checkbox(checked = checked, onCheckedChange = onCheckedChange)
                }
            }
            Text(permission.shortName, style = MaterialTheme.typography.titleMedium)
            Text(permission.description, style = MaterialTheme.typography.bodySmall)
            if (permission.riskLevel == RiskLevel.SPECIAL) {
                Text(
                    text = "High risk — confirm this is necessary for your app.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (permission.riskLevel == RiskLevel.BLOCKED) {
                Text(
                    text = "Blocked — remove this from the manifest to continue.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (permission.riskLevel == RiskLevel.DANGEROUS ||
                permission.riskLevel == RiskLevel.SPECIAL
            ) {
                Text(
                    text = "I understand this permission and approve it for this build",
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
}

@Composable
private fun riskColor(level: RiskLevel) = when (level) {
    RiskLevel.NORMAL -> MaterialTheme.colorScheme.primary
    RiskLevel.DANGEROUS -> MaterialTheme.colorScheme.tertiary
    RiskLevel.SPECIAL -> MaterialTheme.colorScheme.error
    RiskLevel.BLOCKED -> MaterialTheme.colorScheme.error
}

private fun riskLabel(level: RiskLevel): String = when (level) {
    RiskLevel.NORMAL -> "NORMAL"
    RiskLevel.DANGEROUS -> "DANGEROUS — approval required"
    RiskLevel.SPECIAL -> "SPECIAL — high risk"
    RiskLevel.BLOCKED -> "BLOCKED"
}
