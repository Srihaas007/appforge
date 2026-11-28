package com.appforge.app.ui.apps

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.GetApp
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import com.appforge.app.ui.ProjectUiModel
import com.appforge.app.ui.components.*
import com.appforge.app.ui.theme.AfTheme
import com.appforge.app.ui.viewmodel.UiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppsScreen(
    uiState: UiState,
    onOpenProject: (String) -> Unit,
    onInstallProject: (String) -> Unit,
    onLaunchProject: (String) -> Unit,
    onArchiveProject: (String) -> Unit,
    contentPadding: PaddingValues = PaddingValues()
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
        AfCollapsingTopBar(title = "My apps", scrollBehavior = scroll)

        when (uiState) {
            is UiState.Loading -> {
                Column(Modifier.padding(s.gutter), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    repeat(4) { AfSkeleton(Modifier.fillMaxWidth().height(64.dp)) }
                }
            }
            is UiState.Error -> Text(uiState.message, color = c.danger, modifier = Modifier.padding(s.gutter))
            else -> {
                val projects = when (uiState) {
                    is UiState.ProjectList -> uiState.projects
                    else -> emptyList()
                }
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = s.gutter, vertical = s.xs),
                    verticalArrangement = Arrangement.spacedBy(s.sm)
                ) {
                    if (projects.isEmpty()) {
                        item {
                            AfGroup {
                                AfListRow(
                                    title = "No apps yet",
                                    subtitle = "Build something from Home and it will land here."
                                )
                            }
                        }
                    } else {
                        items(projects, key = { it.id }) { project ->
                            AppRow(
                                project = project,
                                onOpen = { onOpenProject(project.id) },
                                onInstall = { onInstallProject(project.id) },
                                onLaunch = { onLaunchProject(project.packageName) },
                                onArchive = { onArchiveProject(project.id) }
                            )
                        }
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}

@Composable
private fun AppRow(
    project: ProjectUiModel,
    onOpen: () -> Unit,
    onInstall: () -> Unit,
    onLaunch: () -> Unit,
    onArchive: () -> Unit
) {
    AfGroup {
        SwipeRevealRow(
            actions = listOf(
                if (project.hasApk && !project.isInstalled) {
                    SwipeAction("Install", Icons.Default.GetApp, onClick = onInstall)
                } else {
                    SwipeAction("Open", Icons.Default.OpenInNew, onClick = onLaunch)
                },
                SwipeAction("Archive", Icons.Default.Archive, danger = true, onClick = onArchive)
            )
        ) {
            AfListRow(
                title = project.name,
                subtitle = buildString {
                    append(project.packageName)
                    when {
                        project.isInstalled -> append(" · Installed")
                        project.hasApk -> append(" · Ready to install")
                        project.lastBuildError != null -> append(" · Failed")
                        else -> append(" · Not built")
                    }
                },
                onClick = onOpen
            )
        }
    }
}
