package com.appforge.app.ui.viewmodel

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.appforge.app.AppForgeApplication
import com.appforge.app.build.OnDeviceBuildEngine
import com.appforge.app.project.ProjectManager
import com.appforge.app.ui.ProjectUiModel
import com.appforge.compiler.api.BuildEvent
import com.appforge.core.models.BuildRequest
import com.appforge.core.models.BuildStage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed class UiState {
    object Loading : UiState()
    object Empty : UiState()
    data class ProjectList(val projects: List<ProjectUiModel>) : UiState()
    data class Building(
        val projectName: String,
        val progress: Float,
        val stage: String
    ) : UiState()
    data class Error(val message: String) : UiState()
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    
    private val projectManager = ProjectManager(application)
    private val buildEngine = OnDeviceBuildEngine(application)
    
    private val _uiState = MutableStateFlow<UiState>(UiState.Loading)
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()
    
    init {
        loadProjects()
    }
    
    fun loadProjects() {
        viewModelScope.launch {
            _uiState.value = UiState.Loading
            try {
                val projects = projectManager.listProjects()
                if (projects.isEmpty()) {
                    _uiState.value = UiState.Empty
                } else {
                    val uiModels = projects.map { project ->
                        ProjectUiModel(
                            id = project.id,
                            name = project.name,
                            packageName = project.packageName,
                            hasApk = projectManager.hasBuiltApk(project.id),
                            isInstalled = isAppInstalled(project.packageName),
                            lastBuildError = project.lastBuildResult?.takeIf { !it.success }?.let {
                                "Build failed with ${it.errorCount} errors"
                            }
                        )
                    }
                    _uiState.value = UiState.ProjectList(uiModels)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load projects", e)
                _uiState.value = UiState.Error(e.message ?: "Failed to load projects")
            }
        }
    }
    
    fun createProject(name: String, packageName: String) {
        viewModelScope.launch {
            try {
                projectManager.createProject(name, packageName)
                loadProjects()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to create project", e)
                _uiState.value = UiState.Error(e.message ?: "Failed to create project")
            }
        }
    }

    /**
     * Create a project from a natural-language prompt and start an on-device build.
     * Package name is derived from a sanitized slug of [prompt].
     */
    fun createAndBuildFromPrompt(prompt: String) {
        viewModelScope.launch {
            try {
                val slug = prompt
                    .lowercase()
                    .replace(Regex("[^a-z0-9]+"), "")
                    .take(18)
                    .ifBlank { "app" }
                val name = prompt.trim().take(40).ifBlank { "New App" }
                val packageName = "com.appforge.generated.$slug"
                val project = projectManager.createProject(name, packageName)
                buildProject(project.id)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to create from prompt", e)
                _uiState.value = UiState.Error(e.message ?: "Failed to start build")
            }
        }
    }

    fun archiveProject(projectId: String) {
        viewModelScope.launch {
            try {
                projectManager.deleteProject(projectId)
                loadProjects()
            } catch (e: Exception) {
                Log.e(TAG, "Archive failed", e)
            }
        }
    }
    
    fun buildProject(projectId: String) {
        viewModelScope.launch {
            val notifier = (getApplication<Application>() as? AppForgeApplication)?.buildNotifier
            try {
                val project = projectManager.getProject(projectId) ?: return@launch
                
                _uiState.value = UiState.Building(
                    projectName = project.name,
                    progress = 0f,
                    stage = "Starting build..."
                )
                notifier?.notifyBuildProgress(project.name, "Starting build…", 0)
                
                buildEngine.build(BuildRequest(projectId)).collect { event ->
                    when (event) {
                        is BuildEvent.Started -> {
                            _uiState.value = UiState.Building(
                                projectName = project.name,
                                progress = 0f,
                                stage = "Build started"
                            )
                            notifier?.notifyBuildProgress(project.name, "Build started", 5)
                        }
                        is BuildEvent.Progress -> {
                            _uiState.value = UiState.Building(
                                projectName = project.name,
                                progress = event.progress.progress,
                                stage = stageName(event.progress.stage)
                            )
                            notifier?.notifyBuildProgress(
                                project.name,
                                stageName(event.progress.stage),
                                (event.progress.progress * 100).toInt()
                            )
                        }
                        is BuildEvent.Completed -> {
                            projectManager.updateBuildResult(projectId, event.result)
                            if (event.result.success) {
                                notifier?.notifyBuildSucceeded(project.name)
                                notifier?.notifyInstallReady(project.name)
                            } else {
                                notifier?.notifyBuildFailed(
                                    project.name,
                                    "Build completed with errors"
                                )
                            }
                            loadProjects()
                        }
                        is BuildEvent.Failed -> {
                            notifier?.notifyBuildFailed(project.name, event.error.toString())
                            _uiState.value = UiState.Error("Build failed: ${event.error}")
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Build failed", e)
                _uiState.value = UiState.Error(e.message ?: "Build failed")
            }
        }
    }
    
    fun installProject(projectId: String) {
        viewModelScope.launch {
            try {
                val apkFile = projectManager.getApkFile(projectId)
                if (apkFile?.exists() == true) {
                    buildEngine.requestInstall(apkFile)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Install failed", e)
                _uiState.value = UiState.Error(e.message ?: "Install failed")
            }
        }
    }
    
    fun launchApp(packageName: String) {
        try {
            val pm = getApplication<Application>().packageManager
            val intent = pm.getLaunchIntentForPackage(packageName)
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                getApplication<Application>().startActivity(intent)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to launch app", e)
        }
    }
    
    private fun isAppInstalled(packageName: String): Boolean {
        return try {
            getApplication<Application>().packageManager.getPackageInfo(packageName, 0)
            true
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }
    }
    
    private fun stageName(stage: BuildStage): String = when (stage) {
        BuildStage.RESOURCE_COMPILATION -> "Compiling resources..."
        BuildStage.JAVA_COMPILATION -> "Compiling Java code..."
        BuildStage.DEX_CONVERSION -> "Converting to DEX..."
        BuildStage.PACKAGING -> "Packaging APK..."
        BuildStage.ALIGNMENT -> "Aligning APK..."
        BuildStage.SIGNING -> "Signing APK..."
        BuildStage.VERIFICATION -> "Verifying signature..."
    }
    
    companion object {
        private const val TAG = "MainViewModel"
    }
}
