package com.appforge.app.ui.viewmodel

import android.app.Application
import android.content.Intent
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
    val apkReady: Boolean = false
) {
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
    
    private val _pipeline = MutableStateFlow<PipelineState?>(null)
    val pipeline: StateFlow<PipelineState?> = _pipeline.asStateFlow()
    private var pipelineJob: Job? = null
    private var pipelineModel: CodeGenModel? = null
    /** Last model input, so "Try again" after a network error repeats the same request. */
    private var lastModelInput: String? = null
    /** Last files we managed to parse (sent back to the model by "Fix with AI"). */
    private var lastFiles: List<GeneratedFile> = emptyList()

    init {
        loadProjects()
    }

    // ----------------------------------------------------------------------------------------
    // Prompt -> AI -> validate -> write -> on-device build -> install (with user confirmation)
    // ----------------------------------------------------------------------------------------

    /**
     * Starts generating an app from [prompt] with [model] (the connected ChatGPT/OpenRouter
     * provider). [model] == null means no account is connected.
     */
    fun startGeneration(prompt: String, model: CodeGenModel?) {
        pipelineJob?.cancel()
        lastFiles = emptyList()
        val name = GenerationContract.sanitizeAppName("", prompt)
        if (model == null) {
            _pipeline.value = PipelineState(
                prompt = prompt, appName = name, modelName = "—",
                phase = PipelinePhase.FAILED, progress = 0f, stage = "No AI account connected",
                attempt = 0, maxAttempts = MAX_ATTEMPTS,
                errors = listOf("Connect ChatGPT or OpenRouter in AI accounts, then try again."),
                failure = FailureKind.NO_ACCOUNT, failedAt = PipelinePhase.GENERATING
            )
            return
        }
        pipelineModel = model
        _pipeline.value = PipelineState(
            prompt = prompt, appName = name, modelName = model.displayName,
            phase = PipelinePhase.GENERATING, progress = 0.05f, stage = "Asking ${model.displayName} to write the app…",
            attempt = 1, maxAttempts = MAX_ATTEMPTS,
            log = listOf("Attempt 1 of $MAX_ATTEMPTS · model: ${model.displayName}")
        )
        val input = GenerationPrompts.initialInput(prompt)
        lastModelInput = input
        pipelineJob = viewModelScope.launch { runModelStep(model, input) }
    }

    /** Sends the errors + current files back to the model for a corrected version, then rebuilds. */
    fun fixWithAi() {
        val st = _pipeline.value ?: return
        val model = pipelineModel ?: return
        if (!st.canFixWithAi) return
        val attempt = st.attempt + 1
        val files = if (st.projectId != null && st.packageName != null) {
            SafeSourceWriter.readJavaSources(javaRoot(st.projectId), st.packageName).ifEmpty { lastFiles }
        } else lastFiles
        val input = GenerationPrompts.fixInput(st.prompt, st.appName, files, st.errors)
        lastModelInput = input
        _pipeline.value = st.copy(
            phase = PipelinePhase.GENERATING, progress = 0.05f, failure = null, failedAt = null,
            errors = emptyList(), // already captured in `input`; don't show stale errors after a fix
            stage = "Sending ${st.errors.size} error(s) back to ${model.displayName}…",
            attempt = attempt,
            log = st.log + "Fix with AI · attempt $attempt of ${st.maxAttempts}"
        )
        pipelineJob = viewModelScope.launch { runModelStep(model, input) }
    }

    /** Repeats the last model request after a network/model error (does not count as an attempt). */
    fun retryGeneration() {
        val st = _pipeline.value ?: return
        val model = pipelineModel ?: return
        val input = lastModelInput ?: return
        if (!st.canRetry) return
        _pipeline.value = st.copy(
            phase = PipelinePhase.GENERATING, progress = 0.05f, failure = null, failedAt = null,
            errors = emptyList(), stage = "Retrying…", log = st.log + "Retrying the last request"
        )
        pipelineJob = viewModelScope.launch { runModelStep(model, input) }
    }

    /** Opens the system installer again (the user confirms; nothing installs silently). */
    fun installGenerated() {
        val id = _pipeline.value?.projectId ?: return
        installProject(id)
    }

    fun dismissPipeline() {
        pipelineJob?.cancel()
        _pipeline.value = null
        loadProjects()
    }

    private fun update(block: (PipelineState) -> PipelineState) {
        _pipeline.value?.let { _pipeline.value = block(it) }
    }

    private fun fail(kind: FailureKind, at: PipelinePhase, stage: String, errors: List<String>) = update {
        it.copy(
            phase = PipelinePhase.FAILED, failure = kind, failedAt = at, stage = stage,
            errors = errors, log = it.log + "Failed: $stage"
        )
    }

    private fun javaRoot(projectId: String): File =
        File(projectManager.getProjectDir(projectId), "src/main/java")

    private suspend fun runModelStep(model: CodeGenModel, input: String) {
        val reply = try {
            model.complete(GenerationPrompts.SYSTEM, input)
        } catch (e: Exception) {
            Log.w(TAG, "Model call threw ${e.javaClass.simpleName}")
            ModelReply.Failed(e.message ?: e.javaClass.simpleName)
        }
        when (reply) {
            is ModelReply.AuthRequired -> fail(FailureKind.AUTH, PipelinePhase.GENERATING, "Sign-in needed", listOf(reply.message))
            is ModelReply.NetworkError -> fail(FailureKind.NETWORK, PipelinePhase.GENERATING, "Network problem", listOf(reply.message))
            is ModelReply.Failed -> fail(FailureKind.MODEL, PipelinePhase.GENERATING, "The AI request failed", listOf(reply.message))
            is ModelReply.Text -> {
                update { it.copy(log = it.log + "Model replied (${reply.text.length} chars)") }
                validateWriteAndBuild(reply.text)
            }
        }
    }

    private suspend fun validateWriteAndBuild(replyText: String) {
        update { it.copy(phase = PipelinePhase.VALIDATING, progress = 0.25f, stage = "Checking the generated files…") }
        val parsed = GenerationContract.parse(replyText)
        if (parsed is ParseResult.Invalid) {
            fail(FailureKind.VALIDATION, PipelinePhase.VALIDATING, "The AI reply was not in the expected format", parsed.errors)
            return
        }
        val app = (parsed as ParseResult.Ok).app
        val st = _pipeline.value ?: return

        // Name and package are fixed on the first successful parse and kept for fix attempts.
        val appName = if (st.projectId == null) GenerationContract.sanitizeAppName(app.appName, st.prompt) else st.appName
        val packageName = st.packageName ?: withContext(Dispatchers.IO) {
            val taken = projectManager.listProjects().map { it.packageName }.toSet()
            GenerationContract.derivePackageName(appName, taken)
        }
        val validation = GenerationContract.validate(app, packageName)
        lastFiles = validation.files
        update {
            it.copy(
                appName = appName, packageName = packageName,
                log = it.log + validation.files.map { f -> "· ${f.path} (${f.content.length} chars)" } +
                    validation.warnings.map { w -> "Warning: $w" }
            )
        }
        if (!validation.isValid) {
            fail(FailureKind.VALIDATION, PipelinePhase.VALIDATING, "The generated files broke AppForge's rules", validation.errors)
            return
        }

        val projectId = try {
            withContext(Dispatchers.IO) {
                val id = st.projectId ?: projectManager.createProject(appName, packageName).id
                SafeSourceWriter.replaceJavaSources(javaRoot(id), packageName, validation.files)
                id
            }
        } catch (e: Exception) {
            Log.w(TAG, "Writing generated sources failed: ${e.javaClass.simpleName}")
            fail(FailureKind.VALIDATION, PipelinePhase.VALIDATING, "Could not write the files", listOf(e.message ?: "I/O error"))
            return
        }
        update {
            it.copy(
                projectId = projectId, phase = PipelinePhase.BUILDING, progress = 0.35f,
                stage = "Compiling on this phone…", log = it.log + "Wrote ${validation.files.size} file(s) to $packageName"
            )
        }
        buildGenerated(projectId)
    }

    private suspend fun buildGenerated(projectId: String) {
        val notifier = (getApplication<Application>() as? AppForgeApplication)?.buildNotifier
        val name = _pipeline.value?.appName ?: "App"
        try {
            buildEngine.build(BuildRequest(projectId)).collect { event ->
                when (event) {
                    is BuildEvent.Started -> notifier?.notifyBuildProgress(name, "Build started", 5)
                    is BuildEvent.Progress -> {
                        val label = stageName(event.progress.stage)
                        update {
                            it.copy(
                                progress = 0.35f + 0.55f * event.progress.progress,
                                stage = label,
                                log = if (it.log.lastOrNull() == label) it.log else it.log + label
                            )
                        }
                        notifier?.notifyBuildProgress(name, label, (event.progress.progress * 100).toInt())
                    }
                    is BuildEvent.Completed -> {
                        projectManager.updateBuildResult(projectId, event.result)
                        if (event.result.success) {
                            notifier?.notifyBuildSucceeded(name)
                            update {
                                it.copy(
                                    phase = PipelinePhase.INSTALLING, progress = 1f, apkReady = true,
                                    stage = "Confirm the install in Android's dialog",
                                    log = it.log + "Build succeeded (${event.result.apkSizeBytes ?: 0} bytes). Opening the system installer…"
                                )
                            }
                            loadProjects()
                            // System installer UI; the user must confirm. No silent install.
                            installProject(projectId)
                        } else {
                            val errors = event.result.diagnostics
                                .filter { d -> d.severity == com.appforge.core.models.DiagnosticSeverity.ERROR }
                                .map { d -> d.message }
                                .ifEmpty { listOf("The build failed without compiler output.") }
                            notifier?.notifyBuildFailed(name, "${errors.size} error(s)")
                            fail(FailureKind.BUILD, PipelinePhase.BUILDING, "The build failed (${errors.size} error(s))", errors)
                            loadProjects()
                        }
                    }
                    is BuildEvent.Failed -> {
                        notifier?.notifyBuildFailed(name, event.error.toString())
                        fail(FailureKind.BUILD, PipelinePhase.BUILDING, "The build crashed", listOf(event.error.toString()))
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Generated build failed", e)
            fail(FailureKind.BUILD, PipelinePhase.BUILDING, "The build crashed", listOf(e.message ?: e.javaClass.simpleName))
        }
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
        /** Total model calls per app: the first generation plus up to two "Fix with AI" attempts. */
        const val MAX_ATTEMPTS = 3
    }
}
