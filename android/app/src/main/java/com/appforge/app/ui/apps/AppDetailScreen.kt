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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.net.Uri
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
    busy: Boolean = false,
    /** Change with screenshot references (Photo Picker URIs). */
    onChangeWithImages: ((String, List<Uri>) -> Unit)? = null,
    /** The user's own name / icon (null = unchanged); backToAuto restores the AI's. */
    onSetIdentity: (name: String?, icon: Uri?, backToAuto: Boolean) -> Unit = { _, _, _ -> },
    onResumePlan: () -> Unit = {},
    onDiscardPlan: () -> Unit = {},
    prefill: String? = null,
    onPrefillUsed: () -> Unit = {}
) {
    val c = AfTheme.colors
    val s = AfTheme.spacing
    var change by rememberSaveable(project.id) { mutableStateOf("") }
    var refImages by remember(project.id) { mutableStateOf(listOf<Uri>()) }
    var nameEdit by rememberSaveable(project.id, project.name) { mutableStateOf(project.name) }
    var pickedIcon by remember(project.id) { mutableStateOf<Uri?>(null) }
    val pickIcon = rememberIconPicker { pickedIcon = it }
    LaunchedEffect(prefill) { if (prefill != null) { change = prefill; onPrefillUsed() } }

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
                    val custom = project.customIconPath
                    if (custom != null) {
                        val bmp = remember(custom, project.versionCode) {
                            runCatching { IconRenderer.customPreview(java.io.File(custom).readBytes(), 144)?.asImageBitmap() }.getOrNull()
                        }
                        bmp?.let {
                            Image(it, contentDescription = "App icon (yours)", modifier = Modifier.size(56.dp))
                            Spacer(Modifier.width(12.dp))
                        }
                    } else project.icon?.let { spec ->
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

            if (project.hasApk) {
                Spacer(Modifier.height(16.dp))
                AfSectionTitle("Share this app")
                ShareAppCard(project)
            }

            project.pendingPlan?.let { pending ->
                Spacer(Modifier.height(16.dp))
                AfSectionTitle("Unfinished change")
                AfCard(modifier = Modifier.testTag("pending_plan")) {
                    Text("A multi-step change stopped before it finished. The finished steps are kept.",
                        style = AfTheme.typography.caption, color = c.textSecondary)
                    Spacer(Modifier.height(6.dp))
                    Text("Next: $pending", style = AfTheme.typography.body, color = c.textPrimary)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AfButton(onClick = onResumePlan, enabled = !busy && aiConnected, modifier = Modifier.testTag("resume_plan")) {
                            Text("Resume", color = c.onAccent)
                        }
                        AfButton(onClick = onDiscardPlan, variant = AfButtonVariant.Secondary, enabled = !busy) {
                            Text("Discard", color = c.textPrimary)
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
                Spacer(Modifier.height(10.dp))
                ReferenceImagesPicker(refImages, { refImages = it }, enabled = !busy)
                Spacer(Modifier.height(12.dp))
                AfButton(
                    onClick = {
                        val h = onChangeWithImages
                        if (h != null && refImages.isNotEmpty()) h(change.trim(), refImages) else onChange(change.trim())
                        refImages = emptyList()
                        change = ""
                    },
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
            AfSectionTitle("Name & icon")
            AfCard(modifier = Modifier.testTag("identity_card")) {
                Text(
                    (if (project.nameOverride == null && project.customIconPath == null) "Auto: the AI picks the name and draws the icon. "
                    else "Yours: kept across AI changes. ") + "Changes apply on the next build or update.",
                    style = AfTheme.typography.caption, color = c.textSecondary
                )
                Spacer(Modifier.height(8.dp))
                BasicTextField(
                    value = nameEdit,
                    onValueChange = { nameEdit = it.take(30) },
                    singleLine = true,
                    textStyle = AfTheme.typography.body.copy(color = c.textPrimary),
                    cursorBrush = SolidColor(c.accent),
                    modifier = Modifier.fillMaxWidth().clip(AfTheme.shapes.md)
                        .background(c.background.copy(alpha = 0.4f)).border(1.dp, c.border, AfTheme.shapes.md)
                        .padding(12.dp).testTag("identity_name")
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AfButton(onClick = pickIcon, variant = AfButtonVariant.Tonal, enabled = !busy, modifier = Modifier.testTag("identity_pick_icon")) {
                        Text(if (pickedIcon == null) "Choose icon image" else "Change image")
                    }
                    pickedIcon?.let { UriThumb(it, 44) }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val dirty = (nameEdit.isNotBlank() && nameEdit.trim() != project.name) || pickedIcon != null
                    AfButton(
                        onClick = {
                            onSetIdentity(nameEdit.trim().takeIf { it != project.name && it.isNotBlank() }, pickedIcon, false)
                            pickedIcon = null
                        },
                        enabled = dirty && !busy, modifier = Modifier.testTag("identity_save")
                    ) { Text("Save", color = if (dirty && !busy) c.onAccent else c.textTertiary) }
                    if (project.nameOverride != null || project.customIconPath != null) {
                        AfButton(onClick = { pickedIcon = null; onSetIdentity(null, null, true) }, variant = AfButtonVariant.Secondary,
                            enabled = !busy, modifier = Modifier.testTag("identity_auto")) { Text("Back to auto", color = c.textPrimary) }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            AfSectionTitle("Permissions")
            AfGroup {
                AfListRow(
                    title = if (project.permissions.isEmpty()) "No permissions" else project.permissions.joinToString(", "),
                    subtitle = "Declared in this app's manifest · tap to review" +
                        (if (project.activities.isEmpty()) "" else "\nScreens: MainActivity, " + project.activities.joinToString(", ")),
                    onClick = onReviewPermissions,
                    modifier = Modifier.testTag("permissions_row")
                )
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

/**
 * Sends this app's signed APK to another Android phone through the share sheet, or saves a copy
 * to Downloads. The other phone installs it with its own installer (and its own confirmation).
 */
@Composable
private fun ShareAppCard(project: ProjectUiModel) {
    val c = AfTheme.colors
    val context = LocalContext.current
    var status by remember(project.id) { mutableStateOf<String?>(null) }
    val apk = remember(project.id, project.versionCode) {
        com.appforge.app.project.ProjectManager(context).getApkFile(project.id)?.takeIf { it.exists() }
    }
    val fileName = remember(project.name, project.versionCode) {
        com.appforge.app.share.ApkSharer.shareFileName(project.name, project.versionCode)
    }
    AfCard(modifier = Modifier.testTag("share_card")) {
        Text(
            "Send $fileName" + (apk?.let { " (${"%.1f".format(it.length() / 1024.0 / 1024.0)} MB)" } ?: "") +
                " to another Android phone with Quick Share, Bluetooth, a messaging app or Drive.",
            style = AfTheme.typography.body, color = c.textPrimary
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "On the other phone, open the file and allow \"Install unknown apps\" for the app it came through " +
                "(Files, Messages, Drive…). Android asks there before installing. Some apps, such as Gmail, block APK files.",
            style = AfTheme.typography.caption, color = c.textSecondary
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AfButton(
                onClick = {
                    status = try {
                        com.appforge.app.share.ApkSharer.share(context, apk!!, project.name, project.versionCode)
                        null
                    } catch (e: Exception) { "Couldn't share: ${e.message}" }
                },
                enabled = apk != null,
                modifier = Modifier.testTag("share_apk")
            ) { Text("Share", color = c.onAccent) }
            if (com.appforge.app.share.ApkSharer.canSaveToDownloads()) {
                AfButton(
                    onClick = {
                        status = try {
                            "Saved to " + com.appforge.app.share.ApkSharer.saveToDownloads(context, apk!!, project.name, project.versionCode)
                        } catch (e: Exception) { "Couldn't save: ${e.message}" }
                    },
                    variant = AfButtonVariant.Secondary,
                    enabled = apk != null,
                    modifier = Modifier.testTag("save_apk")
                ) { Text("Save to Downloads", color = c.textPrimary) }
            }
        }
        status?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, style = AfTheme.typography.caption, color = c.textSecondary, modifier = Modifier.testTag("share_status"))
        }
        if (apk == null) {
            Spacer(Modifier.height(8.dp))
            Text("The APK file is missing; rebuild the app first.", style = AfTheme.typography.caption, color = c.textSecondary)
        }
    }
}
