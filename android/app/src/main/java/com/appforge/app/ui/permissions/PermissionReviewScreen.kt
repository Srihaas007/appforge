package com.appforge.app.ui.permissions

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.appforge.app.permissions.GeneratedAppPermissionReviewer
import com.appforge.app.permissions.GeneratedAppPermissionReviewer.RiskLevel
import com.appforge.app.ui.components.*
import com.appforge.app.ui.theme.AfTheme

private enum class Decision { Approve, Deny }

@Composable
fun PermissionReviewScreen(
    result: GeneratedAppPermissionReviewer.ReviewResult,
    onApproveAndContinue: (approvedPermissions: Set<String>) -> Unit,
    onCancel: () -> Unit
) {
    val c = AfTheme.colors
    val s = AfTheme.spacing
    val decisions = remember {
        mutableStateMapOf<String, Decision>().apply {
            result.permissions
                .filter { it.riskLevel == RiskLevel.NORMAL }
                .forEach { put(it.name, Decision.Approve) }
        }
    }

    val highRisk = remember(result) {
        result.permissions.filter {
            it.riskLevel == RiskLevel.DANGEROUS || it.riskLevel == RiskLevel.SPECIAL
        }
    }
    val canProceed = !result.hasBlocked && highRisk.all { decisions.containsKey(it.name) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            AfBackIcon(onClick = onCancel)
            Text("Permission review", style = AfTheme.typography.headline, color = c.textPrimary)
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = s.gutter),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "Review every permission before build or install. High-risk items need an explicit approve or deny.",
                style = AfTheme.typography.body,
                color = c.textSecondary
            )

            if (result.hasBlocked) {
                AfCard {
                    Text(
                        "This app requests blocked permissions and cannot continue until they are removed.",
                        style = AfTheme.typography.body,
                        color = c.danger
                    )
                }
            }

            if (result.permissions.isEmpty()) {
                AfGroup {
                    AfListRow(title = "No permissions declared in the manifest.")
                }
            }

            result.permissions.forEach { perm ->
                PermissionCard(
                    permission = perm,
                    decision = decisions[perm.name],
                    onDecide = { decisions[perm.name] = it }
                )
            }
            Spacer(Modifier.height(8.dp))
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = s.gutter, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AfButton(
                onClick = onCancel,
                variant = AfButtonVariant.Secondary,
                modifier = Modifier.weight(1f)
            ) {
                Text("Cancel", color = c.textPrimary)
            }
            AfButton(
                onClick = {
                    onApproveAndContinue(
                        decisions.filterValues { it == Decision.Approve }.keys.toSet()
                    )
                },
                enabled = canProceed,
                modifier = Modifier.weight(1f)
            ) {
                Text("Continue", color = if (canProceed) c.onAccent else c.textTertiary)
            }
        }
    }
}

@Composable
private fun PermissionCard(
    permission: GeneratedAppPermissionReviewer.ManifestPermission,
    decision: Decision?,
    onDecide: (Decision) -> Unit
) {
    val c = AfTheme.colors
    val needsDecision = permission.riskLevel == RiskLevel.DANGEROUS ||
        permission.riskLevel == RiskLevel.SPECIAL

    AfCard {
        AfBadge(
            text = riskLabel(permission.riskLevel),
            tone = when (permission.riskLevel) {
                RiskLevel.NORMAL -> AfBadgeTone.Info
                RiskLevel.DANGEROUS -> AfBadgeTone.Warning
                RiskLevel.SPECIAL -> AfBadgeTone.Danger
                RiskLevel.BLOCKED -> AfBadgeTone.Danger
            }
        )
        Spacer(Modifier.height(8.dp))
        Text(permission.shortName, style = AfTheme.typography.headline, color = c.textPrimary)
        Spacer(Modifier.height(4.dp))
        Text(permission.description, style = AfTheme.typography.caption, color = c.textSecondary)
        when (permission.riskLevel) {
            RiskLevel.SPECIAL -> {
                Spacer(Modifier.height(6.dp))
                Text("High risk — confirm this is necessary.", style = AfTheme.typography.caption, color = c.danger)
            }
            RiskLevel.BLOCKED -> {
                Spacer(Modifier.height(6.dp))
                Text("Blocked — remove from the manifest to continue.", style = AfTheme.typography.caption, color = c.danger)
            }
            else -> Unit
        }
        if (needsDecision) {
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AfButton(
                    onClick = { onDecide(Decision.Approve) },
                    variant = if (decision == Decision.Approve) AfButtonVariant.Primary else AfButtonVariant.Secondary,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        "Approve",
                        color = if (decision == Decision.Approve) c.onAccent else c.textPrimary
                    )
                }
                AfButton(
                    onClick = { onDecide(Decision.Deny) },
                    variant = if (decision == Decision.Deny) AfButtonVariant.Danger else AfButtonVariant.Secondary,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        "Deny",
                        color = if (decision == Decision.Deny) c.danger else c.textPrimary
                    )
                }
            }
        }
    }
}

private fun riskLabel(level: RiskLevel): String = when (level) {
    RiskLevel.NORMAL -> "Normal"
    RiskLevel.DANGEROUS -> "Dangerous"
    RiskLevel.SPECIAL -> "Special · high risk"
    RiskLevel.BLOCKED -> "Blocked"
}
