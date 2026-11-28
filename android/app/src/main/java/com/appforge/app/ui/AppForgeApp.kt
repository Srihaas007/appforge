package com.appforge.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.appforge.app.ui.viewmodel.MainViewModel
import com.appforge.app.ui.viewmodel.UiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppForgeApp(
    viewModel: MainViewModel = viewModel(),
    aiProviderConnected: Boolean = false,
    onOpenAiAccounts: (() -> Unit)? = null,
    onOpenPermissionReview: ((manifestXml: String) -> Unit)? = null
) {
    val uiState by viewModel.uiState.collectAsState()
    var showCreateDialog by remember { mutableStateOf(false) }
    var showAiGateDialog by remember { mutableStateOf(false) }

    fun gatedBuild(projectId: String) {
        if (!aiProviderConnected) {
            showAiGateDialog = true
        } else {
            viewModel.buildProject(projectId)
        }
    }

    fun gatedCreate() {
        if (!aiProviderConnected) {
            showAiGateDialog = true
        } else {
            showCreateDialog = true
        }
    }
    
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("AppForge") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary
                ),
                actions = {
                    if (onOpenPermissionReview != null) {
                        TextButton(
                            onClick = {
                                onOpenPermissionReview(
                                    """
                                    <manifest>
                                      <uses-permission android:name="android.permission.INTERNET"/>
                                      <uses-permission android:name="android.permission.CAMERA"/>
                                      <uses-permission android:name="android.permission.RECORD_AUDIO"/>
                                    </manifest>
                                    """.trimIndent()
                                )
                            }
                        ) {
                            Text("Permissions", color = MaterialTheme.colorScheme.onPrimary)
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { gatedCreate() },
                containerColor = MaterialTheme.colorScheme.secondary
            ) {
                Icon(Icons.Default.Add, contentDescription = "Create Project")
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (!aiProviderConnected) {
                AiConnectionGateCard(
                    onConnect = { onOpenAiAccounts?.invoke() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                )
            }

            Box(modifier = Modifier.fillMaxSize()) {
                when (val state = uiState) {
                    is UiState.Loading -> {
                        CircularProgressIndicator(
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }
                    is UiState.Empty -> {
                        EmptyState(
                            modifier = Modifier.align(Alignment.Center),
                            onCreateClick = { gatedCreate() }
                        )
                    }
                    is UiState.ProjectList -> {
                        ProjectList(
                            projects = state.projects,
                            buildEnabled = aiProviderConnected,
                            onBuildClick = ::gatedBuild,
                            onInstallClick = viewModel::installProject,
                            onLaunchClick = viewModel::launchApp
                        )
                    }
                    is UiState.Building -> {
                        BuildingState(
                            projectName = state.projectName,
                            progress = state.progress,
                            stage = state.stage,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }
                    is UiState.Error -> {
                        ErrorState(
                            message = state.message,
                            onRetry = viewModel::loadProjects,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }
                }
            }
        }
    }
    
    if (showCreateDialog) {
        CreateProjectDialog(
            onDismiss = { showCreateDialog = false },
            onCreate = { name, packageName ->
                viewModel.createProject(name, packageName)
                showCreateDialog = false
            }
        )
    }

    if (showAiGateDialog) {
        AlertDialog(
            onDismissRequest = { showAiGateDialog = false },
            title = { Text("Connect an AI account") },
            text = {
                Text(
                    "AppForge needs ChatGPT or OpenRouter to generate and repair apps. " +
                        "Connect an AI account before creating or building projects."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showAiGateDialog = false
                    onOpenAiAccounts?.invoke()
                }) { Text("AI accounts") }
            },
            dismissButton = {
                TextButton(onClick = { showAiGateDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun AiConnectionGateCard(
    onConnect: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Connect an AI account to build",
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Sign in with ChatGPT or OpenRouter so AppForge can generate and fix code on your device. " +
                    "Until then, create and build actions stay locked.",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = { onConnect?.invoke() },
                enabled = onConnect != null
            ) {
                Text("Open AI accounts")
            }
        }
    }
}

@Composable
private fun EmptyState(
    modifier: Modifier = Modifier,
    onCreateClick: () -> Unit
) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "No projects yet",
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Create your first app to get started",
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(24.dp))
        Button(onClick = onCreateClick) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Create Project")
        }
    }
}

@Composable
private fun ProjectList(
    projects: List<ProjectUiModel>,
    buildEnabled: Boolean,
    onBuildClick: (String) -> Unit,
    onInstallClick: (String) -> Unit,
    onLaunchClick: (String) -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(projects, key = { it.id }) { project ->
            ProjectCard(
                project = project,
                buildEnabled = buildEnabled,
                onBuildClick = { onBuildClick(project.id) },
                onInstallClick = { onInstallClick(project.id) },
                onLaunchClick = { onLaunchClick(project.packageName) }
            )
        }
    }
}

@Composable
private fun ProjectCard(
    project: ProjectUiModel,
    buildEnabled: Boolean,
    onBuildClick: () -> Unit,
    onInstallClick: () -> Unit,
    onLaunchClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp)
        ) {
            Text(
                text = project.name,
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = project.packageName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onBuildClick,
                    enabled = buildEnabled,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Build")
                }
                
                if (project.hasApk) {
                    OutlinedButton(
                        onClick = onInstallClick,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Install")
                    }
                }
                
                if (project.isInstalled) {
                    Button(
                        onClick = onLaunchClick,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Launch")
                    }
                }
            }
            
            if (project.lastBuildError != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = project.lastBuildError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun BuildingState(
    projectName: String,
    progress: Float,
    stage: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CircularProgressIndicator()
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Building $projectName",
            style = MaterialTheme.typography.titleMedium
        )
        Spacer(modifier = Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stage,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ErrorState(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Error",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.error
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(24.dp))
        Button(onClick = onRetry) {
            Text("Retry")
        }
    }
}

@Composable
private fun CreateProjectDialog(
    onDismiss: () -> Unit,
    onCreate: (name: String, packageName: String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var packageName by remember { mutableStateOf("") }
    
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create New Project") },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { 
                        name = it
                        if (packageName.isEmpty() || packageName.startsWith("com.example.")) {
                            packageName = "com.example.${it.lowercase().replace(Regex("[^a-z0-9]"), "")}"
                        }
                    },
                    label = { Text("App Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = packageName,
                    onValueChange = { packageName = it },
                    label = { Text("Package Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name, packageName) },
                enabled = name.isNotBlank() && packageName.matches(Regex("^[a-z][a-z0-9]*(\\.[a-z][a-z0-9]*)+$"))
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

// ProjectUiModel lives in ProjectUiModel.kt
