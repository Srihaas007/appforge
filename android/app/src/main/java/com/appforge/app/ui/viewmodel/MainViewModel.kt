package com.appforge.app.ui.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import com.appforge.app.ai.generation.GenLog
import com.appforge.app.ai.generation.ImageInputs
import com.appforge.app.project.AppConfigStore
import android.content.pm.PackageManager
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.appforge.app.AppForgeApplication
import com.appforge.app.ai.generation.CodeGenModel
import com.appforge.app.ai.generation.GeneratedFile
import com.appforge.app.ai.generation.GenerationContract
import com.appforge.app.ai.generation.GenerationPrompts
import com.appforge.app.ai.generation.ModelReply
import com.appforge.app.ai.generation.ParseResult
import com.appforge.app.ai.generation.SafeSourceWriter
import com.appforge.app.build.OnDeviceBuildEngine
import com.appforge.app.project.ProjectManager
import com.appforge.app.ui.ProjectUiModel
import com.appforge.compiler.api.BuildEvent
import com.appforge.core.models.BuildRequest
import com.appforge.core.models.BuildStage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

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

/** Visible steps of the prompt-to-app pipeline. */
enum class PipelinePhase(val label: String) {
    GENERATING("Generating"),
    VALIDATING("Validating"),
    BUILDING("Building"),
    INSTALLING("Installing"),
    FAILED("Failed")
}

enum class FailureKind { NO_ACCOUNT, AUTH, NETWORK, MODEL, VALIDATION, BUILD }

data class PipelineState(
    val prompt: String,
    val appName: String,
    val modelName: String,
    val phase: PipelinePhase,
    val progress: Float,
    val stage: String,
    val attempt: Int,
    val maxAttempts: Int,
    val log: List<String> = emptyList(),
    val errors: List<String> = emptyList(),
    val failure: FailureKind? = null,
    /** Phase that was running when the pipeline failed (for the stage list). */
    val failedAt: PipelinePhase? = null,
    val projectId: String? = null,
    val packageName: String? = null,
    val apkReady: Boolean = false,
    /** "create" (new app), "change" (Change this app), "revert" or "rebuild". */
    val kind: String = "create",
    /** For kind == "change": the original app request (prompt holds the change request). */
    val originalPrompt: String? = null,
    /** versionCode the generated app gets when this run builds successfully. */
    val targetVersionCode: Int = 1,
    /** Multi-step change (KRA-8): 0-based index of the running step, step count and its title. */
    val stepIndex: Int? = null,
    val stepCount: Int = 0,
    val stepTitle: String? = null,
    /** Remarks for the user (e.g. "images were not sent: the model has no vision"). */
    val notices: List<String> = emptyList(),
    /** e.g. "gpt-5.5 · strong (chess, 4 items)" — which model was used and why. */
    val modelChoice: String? = null
) {
    /** "Step 2 of 4: Evaluation bar" while a multi-step change runs, "Planning the change" while planning. */
    val stepLabel: String?
        get() = when {
            stepIndex == null -> null
            stepIndex < 0 -> "Planning the change"
            else -> "Step ${stepIndex + 1} of $stepCount: ${stepTitle.orEmpty()}"
        }

    val isUpdate: Boolean get() = kind != "create"
    val canFixWithAi: Boolean
        get() = phase == PipelinePhase.FAILED &&
            (failure == FailureKind.BUILD || failure == FailureKind.VALIDATION) &&
            attempt < maxAttempts
    val canRetry: Boolean
        get() = phase == PipelinePhase.FAILED && (failure == FailureKind.NETWORK || failure == FailureKind.MODEL)
    val needsSignIn: Boolean
        get() = phase == PipelinePhase.FAILED && (failure == FailureKind.AUTH || failure == FailureKind.NO_ACCOUNT)
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    
    private val projectManager = ProjectManager(application)
    private val buildEngine = OnDeviceBuildEngine(application)
    
    private val _uiState = MutableStateFlow<UiState>(UiState.Loading)
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()
    
    /** Generation runs in the process-wide [GenerationRunner] (survives HOME / leaving the screen). */
    private val runner = GenerationRunner.get(application)
    val pipeline: StateFlow<PipelineState?> = runner.state

    init {
        loadProjects()
        // Refresh "My apps" whenever a generation finishes (success or failure).
        viewModelScope.launch {
            var lastPhase: PipelinePhase? = null
            runner.state.collect { st ->
                val phase = st?.phase
                if (phase != lastPhase && (phase == PipelinePhase.FAILED || phase == PipelinePhase.INSTALLING)) loadProjects()
                lastPhase = phase
            }
        }
    }

    // ----------------------------------------------------------------------------------------
    // Prompt -> AI -> validate -> write -> on-device build -> install: see GenerationRunner.
    // ----------------------------------------------------------------------------------------

    fun startGeneration(prompt: String, model: CodeGenModel?) = runner.start(prompt, model)

    /** New app with optional user name/icon (null = auto) and reference images. */
    fun startGeneration(prompt: String, model: CodeGenModel?, name: String?, iconUri: Uri?, imageUris: List<Uri>) {
        if (model != null) runner.preparing(prompt, name?.trim()?.takeIf { it.isNotEmpty() } ?: "New app", model.displayName, "create")
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val (icon, images) = withContext(Dispatchers.IO) {
                iconUri?.let { ImageInputs.iconPng(ctx, it) } to ImageInputs.prepare(ctx, imageUris)
            }
            runner.start(prompt, model, NewAppOptions(name?.trim()?.takeIf { it.isNotEmpty() }, icon, images))
        }
    }

    /** "Change this app": runs in the background runner; installs as an update. */
    fun startChange(projectId: String, request: String, model: CodeGenModel?) = runner.startChange(projectId, request, model)

    fun startChange(projectId: String, request: String, model: CodeGenModel?, imageUris: List<Uri>) {
        if (imageUris.isEmpty()) return runner.startChange(projectId, request, model)
        if (model != null) runner.preparing(request, projectManager.getProject(projectId)?.name ?: "App", model.displayName, "change", projectId)
        viewModelScope.launch {
            val images = withContext(Dispatchers.IO) { ImageInputs.prepare(getApplication(), imageUris) }
            runner.startChange(projectId, request, model, images)
        }
    }

    fun resumePlan(projectId: String, model: CodeGenModel?) = runner.resumePlan(projectId, model)
    fun discardPlan(projectId: String) { runner.discardPlan(projectId); loadProjects() }

    /**
     * The user's own name and/or icon for an app (kept across AI changes; applied on the next
     * build or update). [backToAuto] restores the AI's name and icon.
     */
    fun setAppIdentity(projectId: String, name: String?, iconUri: Uri?, backToAuto: Boolean = false) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val p = projectManager.getProject(projectId) ?: return@withContext
                val store = AppConfigStore(projectManager.getProjectDir(projectId))
                val cfg = store.load()
                if (backToAuto) {
                    store.clearCustomIcon()
                    val auto = cfg.autoName ?: runner.history(projectId).list().firstOrNull()?.appName ?: p.name
                    store.save(store.load().copy(nameOverride = null, customIcon = false, autoName = auto))
                    projectManager.updateProject(p.copy(name = auto))
                    GenLog.i("App identity: back to auto (name '$auto', AI icon) for ${p.packageName}")
                    return@withContext
                }
                val clean = name?.trim()?.takeIf { it.isNotEmpty() }?.let { GenerationContract.sanitizeAppName(it, p.name) }
                if (clean != null && clean != p.name) {
                    store.save(store.load().copy(nameOverride = clean, autoName = cfg.autoName ?: p.name))
                    projectManager.updateProject(p.copy(name = clean))
                    GenLog.i("App identity: user name '$clean' for ${p.packageName}")
                }
                iconUri?.let { uri ->
                    ImageInputs.iconPng(getApplication(), uri)?.let { png ->
                        store.setCustomIcon(png)
                        GenLog.i("App identity: user icon (${png.size / 1024} KB) for ${p.packageName}")
                    }
                }
            }
            loadProjects()
        }
    }

    fun revertTo(projectId: String, versionCode: Int) = runner.revert(projectId, versionCode)
    /** Rebuild the current code (e.g. after changing the name/icon) and open the installer. */
    fun rebuild(projectId: String) = runner.rebuild(projectId)
    fun fixWithAi() = runner.fixWithAi()
    fun retryGeneration() = runner.retry()
    /** Opens the system installer again (the user confirms; nothing installs silently). */
    fun installGenerated() = runner.install()
    fun dismissPipeline() {
        runner.dismiss()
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
                        val cfgStore = AppConfigStore(projectManager.getProjectDir(project.id))
                        val cfg = cfgStore.load()
                        ProjectUiModel(
                            id = project.id,
                            name = project.name,
                            packageName = project.packageName,
                            hasApk = projectManager.hasBuiltApk(project.id),
                            isInstalled = isAppInstalled(project.packageName),
                            lastBuildError = project.lastBuildResult?.takeIf { !it.success }?.let {
                                "Build failed with ${it.errorCount} errors"
                            },
                            versionCode = project.versionCode,
                            installedVersionCode = installedVersionCode(project.packageName),
                            originalPrompt = project.description,
                            versions = runner.history(project.id).list().reversed().map { v ->
                                com.appforge.app.ui.VersionUi(v.versionCode, v.timestamp, v.kind, v.prompt,
                                    runner.history(project.id).hasSnapshot(v.versionCode))
                            },
                            icon = runner.history(project.id).icon(),
                            permissions = cfg.permissions,
                            activities = cfg.activities,
                            nameOverride = cfg.nameOverride,
                            customIconPath = cfgStore.customIconFile.takeIf { cfg.customIcon && it.exists() }?.absolutePath,
                            pendingPlan = runner.pendingPlan(project.id)?.let { pl ->
                                val i = pl.nextIndex ?: 0
                                "Step ${i + 1} of ${pl.steps.size}: ${pl.steps[i].title} (${pl.doneCount} done)"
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
    
    private fun installedVersionCode(packageName: String): Long? = try {
        getApplication<Application>().packageManager.getPackageInfo(packageName, 0).longVersionCode
    } catch (e: PackageManager.NameNotFoundException) {
        null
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
        const val MAX_ATTEMPTS = GenerationRunner.MAX_ATTEMPTS
    }
}
