package com.appforge.app.ui.apps

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.appforge.app.build.IconRenderer
import com.appforge.app.ui.ProjectUiModel
import com.appforge.app.ui.components.*
import com.appforge.app.ui.theme.AfTheme
import java.text.DateFormat
import java.util.Date

@Composable
fun AppDetailScreen(
    project: ProjectUiModel,
    onInstall: () -> Unit,
    onUpdate: () -> Unit,
    onOpen: () -> Unit,
    onBuild: () -> Unit,
    onReviewPermissions: () -> Unit,
    onBack: () -> Unit,
    /** "Change this app": the change request typed by the user. */
    onChange: (String) -> Unit = {},
    /** Rebuild an earlier version's code as a new version. */
    onRevert: (Int) -> Unit = {},
    aiConnected: Boolean = true,
    busy: Boolean = false
) {
    val c = AfTheme.colors
    val s = AfTheme.spacing
    var change by rememberSaveable(project.id) { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    project.icon?.let { spec ->
                        val bmp = remember(spec) { IconRenderer.legacy(spec, 144).asImageBitmap() }
                        Image(bmp, contentDescription = "App icon", modifier = Modifier.size(56.dp))
                        Spacer(Modifier.width(12.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(project.name, style = AfTheme.typography.title, color = c.textPrimary)
                        Spacer(Modifier.height(4.dp))
                        Text(project.packageName, style = AfTheme.typography.caption, color = c.textSecondary)
                        Text(
                            "Version ${project.versionCode}" + (project.installedVersionCode?.let { " · installed v$it" } ?: ""),
                            style = AfTheme.typography.caption, color = c.textSecondary
                        )
                    }
                }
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
                        AfButton(onClick = onOpen, block = true) {
                            Text("Open", color = c.onAccent)
                        }
                        Spacer(Modifier.height(8.dp))
                        AfButton(onClick = onUpdate, variant = AfButtonVariant.Secondary, block = true) {
                            Text("Rebuild", color = c.textPrimary)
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
            AfSectionTitle("Change this app")
            AfCard {
                Text(
                    "Describe what to change. AppForge sends the current code to your AI account, rebuilds it " +
                        "with the same package and signing key, and installs it as an update (your data stays).",
                    style = AfTheme.typography.caption, color = c.textSecondary
                )
                Spacer(Modifier.height(10.dp))
                BasicTextField(
                    value = change,
                    onValueChange = { change = it },
                    textStyle = AfTheme.typography.body.copy(color = c.textPrimary),
                    cursorBrush = SolidColor(c.accent),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 88.dp)
                        .clip(AfTheme.shapes.md)
                        .background(c.background.copy(alpha = 0.4f))
                        .border(1.dp, c.border, AfTheme.shapes.md)
                        .padding(12.dp)
                        .testTag("change_input"),
                    decorationBox = { inner ->
                        if (change.isEmpty()) {
                            Text("e.g. add a dark mode toggle and make the buttons green",
                                style = AfTheme.typography.body, color = c.textTertiary)
                        }
                        inner()
                    }
                )
                Spacer(Modifier.height(12.dp))
                AfButton(
                    onClick = { onChange(change.trim()) },
                    enabled = change.isNotBlank() && !busy,
                    block = true,
                    modifier = Modifier.testTag("change_apply")
                ) {
                    Text(
                        when {
                            busy -> "Another generation is running…"
                            !aiConnected -> "Connect an AI account"
                            else -> "Apply change"
                        },
                        color = if (change.isNotBlank() && !busy) c.onAccent else c.textTertiary
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            AfSectionTitle("Version history")
            AfGroup {
                if (project.versions.isEmpty()) {
                    AfListRow(
                        title = if (project.hasApk) "Version ${project.versionCode} · latest build" else "No builds yet",
                        subtitle = project.lastBuildError ?: project.originalPrompt.ifBlank { "On-device APK" }
                    )
                } else {
                    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
                    project.versions.forEachIndexed { i, v ->
                        val label = when (v.kind) {
                            "create" -> "Created"
                            "change" -> "Changed"
                            "revert" -> "Restored"
                            else -> "Original"
                        }
                        val latest = i == 0
                        AfListRow(
                            title = "v${v.versionCode} · $label" + if (latest) " · current" else "",
                            subtitle = "${fmt.format(Date(v.timestamp))}\n${v.prompt.ifBlank { "—" }.take(140)}",
                            trailing = if (!latest && v.canRestore && !busy) {
                                {
                                    AfButton(onClick = { onRevert(v.versionCode) }, variant = AfButtonVariant.Tonal) {
                                        Text("Restore")
                                    }
                                }
                            } else null
                        )
                    }
                }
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
