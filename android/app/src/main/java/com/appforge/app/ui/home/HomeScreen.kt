package com.appforge.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.GetApp
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.appforge.app.ui.ProjectUiModel
import com.appforge.app.ui.components.*
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.testTag
import com.appforge.app.ui.theme.AfTheme
import com.appforge.app.ui.viewmodel.UiState

private val IDEA_CHIPS = linkedMapOf(
    "Notes" to "A simple notes app with folders, pinned notes and a dark theme",
    "Habit tracker" to "A habit tracker with daily streaks and a reminder each evening",
    "Tip calculator" to "A tip calculator that splits the bill between friends",
    "Packing list" to "A packing list for trips with reusable checklists"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    uiState: UiState,
    displayName: String?,
    aiConnected: Boolean,
    onOpenAiAccounts: () -> Unit,
    onBuildPrompt: (String) -> Unit,
    onOpenProject: (String) -> Unit,
    onInstallProject: (String) -> Unit,
    onLaunchProject: (String) -> Unit,
    onArchiveProject: (String) -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
    /** Build with the user's own name / icon (null = auto) and reference images. */
    onBuildWithOptions: ((prompt: String, name: String?, icon: android.net.Uri?, images: List<android.net.Uri>) -> Unit)? = null
) {
    val c = AfTheme.colors
    val s = AfTheme.spacing
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var prompt by remember { mutableStateOf("") }
    var showOptions by remember { mutableStateOf(false) }
    var userName by remember { mutableStateOf("") }
    var userIcon by remember { mutableStateOf<android.net.Uri?>(null) }
    var refImages by remember { mutableStateOf(listOf<android.net.Uri>()) }
    val pickIcon = rememberIconPicker { userIcon = it }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
            .nestedScroll(scroll.nestedScrollConnection)
            .padding(contentPadding)
    ) {
        AfCollapsingTopBar(
            title = if (displayName.isNullOrBlank()) "What will you build?" else "Hi, $displayName",
            scrollBehavior = scroll
        )

        when (uiState) {
            is UiState.Loading -> HomeSkeleton()
            is UiState.Error -> {
                Text(uiState.message, color = c.danger, modifier = Modifier.padding(s.gutter))
            }
            else -> {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = s.gutter, vertical = s.xs),
                    verticalArrangement = Arrangement.spacedBy(s.sm)
                ) {
                    item {
                        if (!aiConnected) {
                            AfCard(accentWash = true) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(AfTheme.shapes.md)
                                        .background(c.accentGradient),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Key, null, tint = c.onAccent)
                                }
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    "Connect an AI account to start building",
                                    style = AfTheme.typography.headline,
                                    color = c.textPrimary
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "AppForge uses your own ChatGPT or OpenRouter account to write code — no AppForge cloud account.",
                                    style = AfTheme.typography.label,
                                    color = c.textSecondary,
                                    fontWeight = FontWeight.Normal
                                )
                                Spacer(Modifier.height(14.dp))
                                AfButton(onClick = onOpenAiAccounts, block = true) {
                                    Text("Connect an AI account", color = c.onAccent)
                                }
                            }
                        } else {
                            AfCard {
                                Text("Describe your app", style = AfTheme.typography.label, color = c.textSecondary)
                                Spacer(Modifier.height(8.dp))
                                BasicTextField(
                                    value = prompt,
                                    onValueChange = { prompt = it },
                                    textStyle = AfTheme.typography.body.copy(color = c.textPrimary),
                                    cursorBrush = SolidColor(c.accent),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 96.dp)
                                        .clip(AfTheme.shapes.md)
                                        .background(c.background.copy(alpha = 0.4f))
                                        .border(1.dp, c.border, AfTheme.shapes.md)
                                        .padding(12.dp),
                                    decorationBox = { inner ->
                                        if (prompt.isEmpty()) {
                                            Text(
                                                "A simple notes app with folders and a dark theme",
                                                style = AfTheme.typography.body,
                                                color = c.textTertiary
                                            )
                                        }
                                        inner()
                                    }
                                )
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    IDEA_CHIPS.forEach { (label, value) ->
                                        AfChip(
                                            text = label,
                                            selected = prompt == value,
                                            onClick = { prompt = value }
                                        )
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    if (showOptions) "Hide name, icon & reference ▲" else "Name, icon & reference (optional, Auto by default) ▼",
                                    style = AfTheme.typography.caption, color = c.accent,
                                    modifier = Modifier.clickable { showOptions = !showOptions }.padding(vertical = 4.dp).testTag("home_options")
                                )
                                if (showOptions) {
                                    Spacer(Modifier.height(6.dp))
                                    BasicTextField(
                                        value = userName,
                                        onValueChange = { userName = it.take(30) },
                                        singleLine = true,
                                        textStyle = AfTheme.typography.body.copy(color = c.textPrimary),
                                        cursorBrush = SolidColor(c.accent),
                                        modifier = Modifier.fillMaxWidth().clip(AfTheme.shapes.md)
                                            .background(c.background.copy(alpha = 0.4f)).border(1.dp, c.border, AfTheme.shapes.md)
                                            .padding(12.dp).testTag("home_name"),
                                        decorationBox = { inner ->
                                            if (userName.isEmpty()) Text("App name: Auto (the AI picks one)", style = AfTheme.typography.body, color = c.textTertiary)
                                            inner()
                                        }
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        AfButton(onClick = pickIcon, variant = AfButtonVariant.Tonal, modifier = Modifier.testTag("home_icon")) {
                                            Text(if (userIcon == null) "Icon: Auto · choose image" else "Change icon image")
                                        }
                                        userIcon?.let { u -> UriThumb(u, 44) }
                                        if (userIcon != null) Text("Auto", style = AfTheme.typography.caption, color = c.accent,
                                            modifier = Modifier.clickable { userIcon = null }.padding(6.dp))
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    ReferenceImagesPicker(refImages, { refImages = it })
                                }
                                Spacer(Modifier.height(12.dp))
                                AfButton(
                                    onClick = {
                                        val h = onBuildWithOptions
                                        if (h != null && (userName.isNotBlank() || userIcon != null || refImages.isNotEmpty()))
                                            h(prompt.trim(), userName.trim().ifBlank { null }, userIcon, refImages)
                                        else onBuildPrompt(prompt.trim())
                                    },
                                    enabled = prompt.isNotBlank(),
                                    block = true
                                ) {
                                    Icon(Icons.Default.Build, null, tint = c.onAccent, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Build", color = c.onAccent)
                                }
                            }
                        }
                    }

                    item { AfSectionTitle("My apps · swipe for actions") }

                    val projects = when (uiState) {
                        is UiState.ProjectList -> uiState.projects
                        is UiState.Empty -> emptyList()
                        is UiState.Building -> emptyList()
                        else -> emptyList()
                    }

                    if (projects.isEmpty()) {
                        item {
                            AfGroup {
                                AfListRow(
                                    title = "No apps yet",
                                    subtitle = "Your builds will show up here."
                                )
                            }
                        }
                    } else {
                        items(projects, key = { it.id }) { project ->
                            AfGroup {
                                SwipeRevealRow(
                                    actions = listOf(
                                        if (project.hasApk && !project.isInstalled) {
                                            SwipeAction("Install", Icons.Default.GetApp) {
                                                onInstallProject(project.id)
                                            }
                                        } else {
                                            SwipeAction("Open", Icons.Default.OpenInNew) {
                                                onLaunchProject(project.packageName)
                                            }
                                        },
                                        SwipeAction("Archive", Icons.Default.Archive, danger = true) {
                                            onArchiveProject(project.id)
                                        }
                                    )
                                ) {
                                    AfListRow(
                                        title = project.name,
                                        subtitle = project.packageName + if (project.hasApk) " · APK ready" else "",
                                        onClick = { onOpenProject(project.id) }
                                    )
                                }
                            }
                        }
                    }

                    if (uiState is UiState.Building) {
                        item {
                            AfCard {
                                Text("Building ${uiState.projectName}", style = AfTheme.typography.headline, color = c.textPrimary)
                                Spacer(Modifier.height(8.dp))
                                Text(uiState.stage, style = AfTheme.typography.body, color = c.textSecondary)
                            }
                        }
                    }

                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}


@Composable
private fun HomeSkeleton() {
    Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AfSkeleton(Modifier.fillMaxWidth(0.75f).height(36.dp))
        AfSkeleton(Modifier.fillMaxWidth(0.4f).height(16.dp))
        AfSkeleton(Modifier.fillMaxWidth().height(160.dp))
        AfSkeleton(Modifier.fillMaxWidth(0.3f).height(12.dp))
        repeat(3) { AfSkeleton(Modifier.fillMaxWidth().height(56.dp)) }
    }
}
