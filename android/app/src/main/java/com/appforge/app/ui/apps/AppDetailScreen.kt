package com.appforge.app.ui.apps

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.appforge.app.ui.ProjectUiModel
import com.appforge.app.ui.components.*
import com.appforge.app.ui.theme.AfTheme

@Composable
fun AppDetailScreen(
    project: ProjectUiModel,
    onInstall: () -> Unit,
    onUpdate: () -> Unit,
    onOpen: () -> Unit,
    onBuild: () -> Unit,
    onReviewPermissions: () -> Unit,
    onBack: () -> Unit
) {
    val c = AfTheme.colors
    val s = AfTheme.spacing

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            AfBackIcon(onClick = onBack)
            Text(project.name, style = AfTheme.typography.headline, color = c.textPrimary)
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = s.gutter)
        ) {
            AfCard {
                Text(project.name, style = AfTheme.typography.title, color = c.textPrimary)
                Spacer(Modifier.height(4.dp))
                Text(project.packageName, style = AfTheme.typography.caption, color = c.textSecondary)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        project.isInstalled -> AfBadge("Installed", AfBadgeTone.Success, dot = true)
                        project.hasApk -> AfBadge("APK ready", AfBadgeTone.Info, dot = true)
                        project.lastBuildError != null -> AfBadge("Build failed", AfBadgeTone.Danger)
                        else -> AfBadge("Not built", AfBadgeTone.Neutral)
                    }
                }
                Spacer(Modifier.height(16.dp))
                when {
                    project.isInstalled && project.hasApk -> {
                        AfButton(onClick = onUpdate, block = true) {
                            Text("Update", color = c.onAccent)
                        }
                        Spacer(Modifier.height(8.dp))
                        AfButton(onClick = onOpen, variant = AfButtonVariant.Secondary, block = true) {
                            Text("Open", color = c.textPrimary)
                        }
                    }
                    project.hasApk -> {
                        AfButton(onClick = onInstall, block = true) {
                            Text("Install", color = c.onAccent)
                        }
                    }
                    else -> {
                        AfButton(onClick = onBuild, block = true) {
                            Text("Build", color = c.onAccent)
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            AfSectionTitle("Version history")
            AfGroup {
                AfListRow(
                    title = if (project.hasApk) "Latest build" else "No builds yet",
                    subtitle = if (project.lastBuildError != null) project.lastBuildError else "On-device APK"
                )
            }

            Spacer(Modifier.height(16.dp))
            AfSectionTitle("Permissions")
            AfGroup {
                AfListRow(
                    title = "Permission summary",
                    subtitle = "Review what this generated app will request",
                    onClick = onReviewPermissions
                )
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}
