package com.appforge.app.ui.viewmodel

import android.app.Application
import android.content.Context
import com.appforge.app.AppForgeApplication
import com.appforge.app.ai.generation.CodeGenModel
import com.appforge.app.ai.generation.CallOptions
import com.appforge.app.ai.generation.ChangePlan
import com.appforge.app.ai.generation.ComplexityHeuristic
import com.appforge.app.ai.generation.ImageInput
import com.appforge.app.ai.generation.ModelTier
import com.appforge.app.ai.generation.PlanPrompts
import com.appforge.app.ai.generation.PlanStore
import com.appforge.app.ai.generation.TaskSplitter
import com.appforge.app.project.AppConfig
import com.appforge.app.project.AppConfigStore
import com.appforge.app.ai.generation.GenLog
import com.appforge.app.ai.generation.GeneratedFile
import com.appforge.app.ai.generation.GenerationContract
import com.appforge.app.ai.generation.GenerationPrompts
import com.appforge.app.ai.generation.IconSpec
import com.appforge.app.ai.generation.UiKitTemplate
import com.appforge.app.project.AppVersion
import com.appforge.app.project.ProjectHistory
import com.appforge.app.ai.generation.ModelReply
import com.appforge.app.ai.generation.ParseResult
import com.appforge.app.ai.generation.SafeSourceWriter
import com.appforge.app.ai.generation.StepTimer
import com.appforge.app.ai.generation.StreamingProgress
import com.appforge.app.ai.provider.AppForegroundGate
import com.appforge.app.build.OnDeviceBuildEngine
import com.appforge.app.generation.GenerationService
import com.appforge.app.project.ProjectManager
import com.appforge.compiler.api.BuildEvent
import com.appforge.core.models.BuildRequest
import com.appforge.core.models.BuildStage
import com.appforge.core.models.DiagnosticSeverity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/** Options for a new app: the user's own name / icon PNG (null = auto) and reference images. */
data class NewAppOptions(
    val name: String? = null,
    val iconPng: ByteArray? = null,
    val images: List<ImageInput> = emptyList()
)

/**
 * Process-wide owner of the prompt -> AI -> validate -> write -> build -> install pipeline.
 *
 * It runs in its own application scope (not viewModelScope), so leaving the screen or pressing
 * HOME does not cancel it, and [GenerationService] (a dataSync foreground service) keeps the
 * process and its network access alive while it runs. The UI just observes [state].
 * Install is never silent: the system installer always asks the user to confirm.
 */
class GenerationRunner private constructor(private val app: Application) {

    companion object {
        /** Total model calls per app: the first generation plus up to two "Fix with AI" attempts. */
        const val MAX_ATTEMPTS = 3
        /**
         * Hard cap on one model call (all HTTP requests included). The stream itself fails after
         * 120 s of silence, so this only stops a reply that keeps streaming for very long: a
         * ~30k-char chess game already takes ~165 s at ~170 chars/s, and a full rewrite of a
         * bigger app could pass the old 6-minute cap.
         */
        const val MODEL_TIMEOUT_MS = 10 * 60_000L

        @Volatile private var instance: GenerationRunner? = null

        fun get(context: Context): GenerationRunner =
            instance ?: synchronized(this) {
                instance ?: GenerationRunner(context.applicationContext as Application).also { instance = it }
            }

        fun isTerminal(s: PipelineState?): Boolean =
            s == null || s.phase == PipelinePhase.FAILED || (s.phase == PipelinePhase.INSTALLING && s.apkReady)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val projectManager = ProjectManager(app)
    private val buildEngine = OnDeviceBuildEngine(app)
    private val notifier get() = (app as? AppForgeApplication)?.buildNotifier

    private val _state = MutableStateFlow<PipelineState?>(null)
    val state: StateFlow<PipelineState?> = _state.asStateFlow()

    private var job: Job? = null
    private var model: CodeGenModel? = null
    /** The last model request (repeated by Retry). */
    private var lastCall: ModelCall? = null
    /** Reference images of the current request (kept for fixes and plan steps). */
    private var images: List<ImageInput> = emptyList()
    /** Name/icon chosen by the user for the app being created (null = auto). */
    private var newAppOptions: NewAppOptions? = null
    /** The multi-step plan being applied (KRA-8), persisted in history/plan.json. */
    private var plan: ChangePlan? = null
    private var stepTimer = StepTimer()
    /** A single-shot change that timed out is re-run once as a multi-step plan. */
    private var autoSplitTried = false

    private enum class CallKind { CODE, PLAN }
    private data class ModelCall(val kind: CallKind, val instructions: String, val input: String, val options: CallOptions)
    private var lastFiles: List<GeneratedFile> = emptyList()
    /**
     * Files the next reply is applied to (a change or a fix may send only what it changes).
     * null for a brand-new app, whose reply must contain every file.
     */
    private var mergeBase: List<GeneratedFile>? = null
    /** Project metadata before a change/revert wrote anything, to roll back to on failure. */
    private var rollback: Rollback? = null

    private data class Rollback(val projectId: String, val versionCode: Int, val versionName: String,
                                val files: List<GeneratedFile>, val icon: IconSpec?, val config: AppConfig? = null)
    private var runTimer = StepTimer()

    // ---------------------------------------------------------------------------------- API

    fun start(prompt: String, model: CodeGenModel?, options: NewAppOptions = NewAppOptions()) {
        job?.cancel()
        lastFiles = emptyList()
        mergeBase = null
        rollback = null
        plan = null
        runTimer = StepTimer()
        images = options.images
        val userName = options.name?.trim()?.takeIf { it.isNotEmpty() }?.let { GenerationContract.sanitizeAppName(it, prompt) }
        newAppOptions = options.copy(name = userName)
        val name = userName ?: GenerationContract.sanitizeAppName("", prompt)
        GenLog.i("=== Generation start: prompt=${prompt.length} chars, provider=${model?.displayName ?: "none"}, name='$name'" +
            " (${if (userName != null) "user name" else "auto name"}, ${if (options.iconPng != null) "user icon ${options.iconPng.size / 1024} KB" else "auto icon"}, " +
            "reference images=${images.size})")
        if (model == null) {
            GenLog.w("No AI account connected — stopping before any request")
            _state.value = PipelineState(
                prompt = prompt, appName = name, modelName = "—",
                phase = PipelinePhase.FAILED, progress = 0f, stage = "No AI account connected",
                attempt = 0, maxAttempts = MAX_ATTEMPTS,
                errors = listOf("Connect ChatGPT or OpenRouter in AI accounts, then try again."),
                failure = FailureKind.NO_ACCOUNT, failedAt = PipelinePhase.GENERATING
            )
            return
        }
        this.model = model
        _state.value = PipelineState(
            prompt = prompt, appName = name, modelName = model.displayName,
            phase = PipelinePhase.GENERATING, progress = 0.05f, stage = "Asking ${model.displayName} to write the app…",
            attempt = 1, maxAttempts = MAX_ATTEMPTS,
            log = listOf("Attempt 1 of $MAX_ATTEMPTS · model: ${model.displayName}")
        )
        val input = GenerationPrompts.initialInput(prompt, images.size, userName)
        launchModelStep(model, ModelCall(CallKind.CODE, GenerationPrompts.SYSTEM, input, optionsFor(prompt, 0, 1, "new app")))
    }

    /**
     * Shows the run at once while the caller prepares picked images off the main thread, so the
     * progress screen has a state to show (it closes itself when there is none).
     */
    fun preparing(prompt: String, appName: String, modelName: String, kind: String, projectId: String? = null) {
        job?.cancel()
        _state.value = PipelineState(
            prompt = prompt, appName = appName, modelName = modelName, phase = PipelinePhase.GENERATING,
            progress = 0.02f, stage = "Preparing the images…", attempt = 1, maxAttempts = MAX_ATTEMPTS,
            kind = kind, projectId = projectId
        )
    }

    /** Model tier for this request by a cheap local heuristic (no extra model call). */
    private fun optionsFor(text: String, codeChars: Int, attempt: Int, purpose: String, forceTier: ModelTier? = null): CallOptions {
        val c = ComplexityHeuristic.choose(text, codeChars, attempt, images.size)
        val tier = forceTier ?: c.tier
        val reason = if (forceTier != null) "$purpose" else c.reason
        GenLog.i("Model choice: $tier for $purpose (score ${c.score}: ${c.reason}${if (forceTier != null) "; forced $forceTier" else ""})")
        update { it.copy(modelChoice = "${tier.name.lowercase()} · $reason") }
        return CallOptions(tier, reason, images, purpose)
    }

    /**
     * "Change this app": sends the change request + the app's current sources, original prompt,
     * change history and icon to the model; the reply is validated and rebuilt with the SAME
     * package name and signing key and a higher versionCode, so it installs as an update.
     */
    fun startChange(projectId: String, changeRequest: String, model: CodeGenModel?, images: List<ImageInput> = emptyList()) {
        job?.cancel()
        lastFiles = emptyList()
        runTimer = StepTimer()
        this.images = images
        newAppOptions = null
        plan = null
        autoSplitTried = false
        val project = projectManager.getProject(projectId) ?: run {
            GenLog.w("Change: project ${projectId.take(8)} not found")
            return
        }
        mergeBase = null
        rollback = null
        val history = history(projectId)
        val onDisk = SafeSourceWriter.readJavaSources(javaRoot(projectId), project.packageName)
            .filter { !GenerationContract.isProvided(it.path) }
        // Start from the last version that BUILT, not from whatever is on disk: before v0.1.8 a
        // failed change left its broken sources here, so the next change started from broken code.
        val latest = history.latest()
        val good = latest?.let { history.snapshot(it.versionCode) }.orEmpty()
        val files = if (good.isNotEmpty()) good else onDisk
        if (good.isNotEmpty() && !sameFiles(good, onDisk)) {
            GenLog.w("Change: sources on disk differ from the last built version v${latest?.versionCode} " +
                "(an earlier change failed?) → restoring v${latest?.versionCode} first")
            try { writeSources(projectId, project.packageName, good) } catch (e: Exception) {
                GenLog.w("Change: could not restore the last built sources", e)
            }
        }
        if (latest == null && files.isNotEmpty()) {
            // An app generated before v0.1.7: adopt its current state as the first recorded version.
            history.record(AppVersion(project.versionCode, project.modifiedAt, "original", project.description, project.name), files)
            GenLog.i("Change: adopted existing sources as version ${project.versionCode} (no history yet)")
        }
        val target = history.nextVersionCode(project.versionCode)
        val original = history.list().firstOrNull()?.prompt?.takeIf { it.isNotBlank() } ?: project.description
        val icon = history.icon() ?: IconSpec.fallback(project.name)
        GenLog.i("=== Change start: project=${projectId.take(8)} package=${project.packageName} " +
            "v${project.versionCode} → v$target, request=${changeRequest.length} chars, files=${files.size}, " +
            "history=${history.list().size}, provider=${model?.displayName ?: "none"}")
        val base = PipelineState(
            prompt = changeRequest, appName = project.name, modelName = model?.displayName ?: "—",
            phase = PipelinePhase.GENERATING, progress = 0.05f, stage = "Asking ${model?.displayName ?: "the AI"} to change the app…",
            attempt = 1, maxAttempts = MAX_ATTEMPTS, projectId = projectId, packageName = project.packageName,
            kind = "change", originalPrompt = original, targetVersionCode = target,
            log = listOf("Change · ${project.name} v${project.versionCode} → v$target · model: ${model?.displayName ?: "—"}")
        )
        if (model == null) {
            _state.value = base.copy(phase = PipelinePhase.FAILED, stage = "No AI account connected",
                errors = listOf("Connect ChatGPT or OpenRouter in AI accounts, then try again."),
                failure = FailureKind.NO_ACCOUNT, failedAt = PipelinePhase.GENERATING)
            return
        }
        if (files.isEmpty()) {
            _state.value = base.copy(phase = PipelinePhase.FAILED, stage = "This app has no source files",
                errors = listOf("Build the app first, then change it."), failure = FailureKind.VALIDATION,
                failedAt = PipelinePhase.GENERATING, attempt = MAX_ATTEMPTS)
            return
        }
        this.model = model
        mergeBase = files
        val config = AppConfigStore(projectManager.getProjectDir(projectId)).load()
        rollback = Rollback(projectId, project.versionCode, project.versionName, files, history.icon(), config)
        PlanStore(projectManager.getProjectDir(projectId)).clear()
        _state.value = base
        if (images.isNotEmpty()) GenLog.i("Change: ${images.size} reference image(s): ${images.joinToString()}")
        val codeChars = files.sumOf { it.content.length }
        val decision = TaskSplitter.decide(changeRequest, codeChars)
        GenLog.i("Change: split decision = ${decision.split} (${decision.reason})")
        if (decision.split) {
            beginPlanning(model, decision.reason)
            return
        }
        val input = GenerationPrompts.editInput(original, project.name, history.changePrompts(), files, icon, changeRequest,
            images.size, config.permissions, config.activities)
        GenLog.i("Change: model input ${input.length} chars (${files.size} file(s), " +
            "$codeChars chars of source; the reply may send only changed files)")
        launchModelStep(model, ModelCall(CallKind.CODE, GenerationPrompts.SYSTEM, input, optionsFor(changeRequest, codeChars, 1, "change")))
    }

    // ------------------------------------------------------------------- multi-step changes

    /** Asks for a short ordered plan of small steps (KRA-8); each step is then a small partial edit. */
    private fun beginPlanning(m: CodeGenModel, reason: String) {
        val st = _state.value ?: return
        val files = mergeBase ?: return
        plan = null
        GenLog.i("Plan: splitting the change into steps ($reason) → planning call")
        val input = PlanPrompts.plannerInput(st.prompt, st.appName, files)
        update {
            it.copy(stepIndex = -1, stepCount = 0, stepTitle = null, phase = PipelinePhase.GENERATING, progress = 0.05f,
                failure = null, failedAt = null, errors = emptyList(), attempt = 1,
                stage = "Planning the change in small steps…", log = it.log + "Splitting the change into steps ($reason)")
        }
        // Planning is a short reply: the fast tier is enough and keeps it quick.
        launchModelStep(m, ModelCall(CallKind.PLAN, PlanPrompts.PLANNER_SYSTEM, input,
            optionsFor(st.prompt, 0, 1, "planning", forceTier = ModelTier.FAST)))
    }

    private suspend fun onPlanReply(m: CodeGenModel, text: String) {
        val st = _state.value ?: return
        val projectId = st.projectId ?: return
        when (val r = PlanPrompts.parsePlan(text)) {
            is PlanPrompts.PlanParse.Invalid -> {
                GenLog.w("Plan: unreadable plan: ${r.error.take(200)}")
                fail(FailureKind.MODEL, PipelinePhase.GENERATING, "The AI's step plan could not be read",
                    listOf(r.error, "Tap Retry to ask for the plan again."))
            }
            is PlanPrompts.PlanParse.Ok -> {
                val base = mergeBase.orEmpty()
                val p = ChangePlan(st.prompt, rollback?.versionCode ?: (st.targetVersionCode - 1), st.targetVersionCode,
                    r.steps, reason = st.log.lastOrNull { it.startsWith("Splitting") }.orEmpty())
                GenLog.i("Plan: ${p.steps.size} step(s): " + p.steps.mapIndexed { i, s ->
                    "${i + 1}. ${s.title.take(60)} [${s.files.joinToString()}]" }.joinToString(" | "))
                withContext(Dispatchers.IO) {
                    val store = PlanStore(projectManager.getProjectDir(projectId))
                    store.save(p)
                    store.saveCheckpoint(base)
                }
                plan = p
                update { it.copy(log = it.log + p.steps.mapIndexed { i, s -> "Plan ${i + 1}/${p.steps.size}: ${s.title}" }) }
                runStep(m, 0)
            }
        }
    }

    /** Sends step [index] of [plan] as a small partial edit on top of the last good step. */
    private suspend fun runStep(m: CodeGenModel, index: Int) {
        val p = plan ?: return
        val st = _state.value ?: return
        val projectId = st.projectId ?: return
        val step = p.steps[index]
        val dir = projectManager.getProjectDir(projectId)
        val files = withContext(Dispatchers.IO) { PlanStore(dir).checkpointFiles() }.ifEmpty { mergeBase.orEmpty() }
        mergeBase = files
        lastFiles = emptyList()
        stepTimer = StepTimer()
        val hist = history(projectId)
        val config = AppConfigStore(dir).load()
        val request = PlanPrompts.stepRequest(p, index)
        val input = GenerationPrompts.editInput(st.originalPrompt.orEmpty(), st.appName, hist.changePrompts(), files,
            hist.icon() ?: IconSpec.fallback(st.appName), request, images.size, config.permissions, config.activities)
        GenLog.i("Plan step ${index + 1}/${p.steps.size} '${step.title.take(60)}': input=${input.length} chars (${files.size} file(s))")
        val label = "Step ${index + 1} of ${p.steps.size}: ${step.title}"
        update {
            it.copy(stepIndex = index, stepCount = p.steps.size, stepTitle = step.title,
                phase = PipelinePhase.GENERATING, progress = 0.05f, failure = null, failedAt = null, errors = emptyList(),
                attempt = 1, stage = "Asking ${m.displayName}…", log = it.log + label)
        }
        val call = ModelCall(CallKind.CODE, GenerationPrompts.SYSTEM, input,
            optionsFor(step.title + "\n" + step.instructions, files.sumOf { it.content.length }, 1, "step ${index + 1}/${p.steps.size}"))
        lastCall = call
        runModelStep(m, call)
    }

    /** True when a plan is running and the step that just built was not the last one. */
    private fun isIntermediateStep(): Boolean {
        val p = plan ?: return false
        val i = _state.value?.stepIndex ?: return false
        return i in 0 until p.steps.size - 1
    }

    /** After a step built: checkpoint its sources and continue with the next step (same coroutine). */
    private suspend fun completeStep(projectId: String) {
        val p = plan ?: return
        val i = _state.value?.stepIndex ?: return
        val secs = (stepTimer.ms() / 1000).toInt()
        val pkg = _state.value?.packageName ?: return
        val updated = p.withStep(i) { it.copy(status = "done", seconds = secs) }
        plan = updated
        withContext(Dispatchers.IO) {
            val store = PlanStore(projectManager.getProjectDir(projectId))
            store.save(updated)
            store.saveCheckpoint(SafeSourceWriter.readJavaSources(javaRoot(projectId), pkg).filter { !GenerationContract.isProvided(it.path) })
        }
        GenLog.i("Plan step ${i + 1}/${p.steps.size} done in ${secs}s (compiled OK) — checkpoint saved")
        update { it.copy(log = it.log + "Step ${i + 1} of ${p.steps.size} done in ${secs}s (compiles)") }
        val m = model ?: return
        runStep(m, i + 1)
    }

    /** A saved, unfinished multi-step change for this project (shown as "Resume" on the detail screen). */
    fun pendingPlan(projectId: String): ChangePlan? {
        val p = PlanStore(projectManager.getProjectDir(projectId)).load() ?: return null
        if (p.nextIndex == null) return null
        val latest = history(projectId).latest()?.versionCode
        return if (latest == null || latest == p.baseVersion) p else null
    }

    fun discardPlan(projectId: String) {
        PlanStore(projectManager.getProjectDir(projectId)).clear()
        GenLog.i("Plan: discarded for ${projectId.take(8)}")
    }

    /** Resumes a saved plan from its last good step (after a failure, dismissal or app restart). */
    fun resumePlan(projectId: String, model: CodeGenModel?) {
        val saved = pendingPlan(projectId) ?: return
        val project = projectManager.getProject(projectId) ?: return
        job?.cancel()
        runTimer = StepTimer()
        lastFiles = emptyList()
        images = emptyList()
        val history = history(projectId)
        val latest = history.latest()
        val good = latest?.let { history.snapshot(it.versionCode) }.orEmpty()
        val next = saved.nextIndex ?: return
        GenLog.i("=== Plan resume: ${project.packageName} step ${next + 1}/${saved.steps.size} (${saved.doneCount} done)")
        val base = PipelineState(
            prompt = saved.request, appName = project.name, modelName = model?.displayName ?: "—",
            phase = PipelinePhase.GENERATING, progress = 0.05f, stage = "Resuming…",
            attempt = 1, maxAttempts = MAX_ATTEMPTS, projectId = projectId, packageName = project.packageName,
            kind = "change", originalPrompt = history.list().firstOrNull()?.prompt ?: project.description,
            targetVersionCode = saved.targetVersion, stepIndex = next, stepCount = saved.steps.size, stepTitle = saved.steps[next].title,
            log = listOf("Resume · ${project.name} · step ${next + 1} of ${saved.steps.size}")
        )
        if (model == null) {
            _state.value = base.copy(phase = PipelinePhase.FAILED, stage = "No AI account connected",
                errors = listOf("Connect ChatGPT or OpenRouter in AI accounts, then try again."),
                failure = FailureKind.NO_ACCOUNT, failedAt = PipelinePhase.GENERATING)
            return
        }
        this.model = model
        plan = saved
        mergeBase = good
        rollback = Rollback(projectId, project.versionCode, project.versionName, good, history.icon(),
            AppConfigStore(projectManager.getProjectDir(projectId)).load())
        _state.value = base
        GenerationService.start(app)
        job = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    projectManager.updateProject(project.copy(versionCode = saved.targetVersion, versionName = versionName(saved.targetVersion)))
                }
                runStep(model, next)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                GenLog.w("Plan resume crashed", e)
                fail(FailureKind.MODEL, PipelinePhase.GENERATING, "Something went wrong", listOf(GenLog.describe(e)))
            }
        }
    }

    /** Rebuilds a saved version's sources as a NEW version (higher versionCode), then installs it. */
    fun revert(projectId: String, versionCode: Int) {
        job?.cancel()
        runTimer = StepTimer()
        val project = projectManager.getProject(projectId) ?: return
        val history = history(projectId)
        val v = history.list().find { it.versionCode == versionCode } ?: return
        val files = history.snapshot(versionCode)
        if (files.isEmpty()) {
            GenLog.w("Revert: no snapshot for v$versionCode")
            return
        }
        val target = history.nextVersionCode(project.versionCode)
        mergeBase = null
        plan = null
        images = emptyList()
        val current = history.latest()?.let { history.snapshot(it.versionCode) }.orEmpty()
        rollback = if (current.isNotEmpty())
            Rollback(projectId, project.versionCode, project.versionName, current, history.icon()) else null
        GenLog.i("=== Revert: ${project.packageName} to the code of v$versionCode as v$target (${files.size} files)")
        _state.value = PipelineState(
            prompt = "Revert to version $versionCode", appName = project.name, modelName = "—",
            phase = PipelinePhase.BUILDING, progress = 0.35f, stage = "Restoring version $versionCode…",
            attempt = MAX_ATTEMPTS, maxAttempts = MAX_ATTEMPTS, projectId = projectId, packageName = project.packageName,
            kind = "revert", originalPrompt = history.list().firstOrNull()?.prompt, targetVersionCode = target,
            log = listOf("Revert · v$versionCode → new v$target")
        )
        GenerationService.start(app)
        job = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    v.icon?.let { history.saveIcon(it) }
                    writeSources(projectId, project.packageName, files)
                    projectManager.updateProject(projectManager.getProject(projectId)!!.copy(
                        versionCode = target, versionName = versionName(target)))
                }
                buildGenerated(projectId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                GenLog.w("Revert crashed", e)
                fail(FailureKind.BUILD, PipelinePhase.BUILDING, "Could not restore that version", listOf(GenLog.describe(e)))
            }
        }
    }

    /**
     * Rebuilds the current sources (same versionCode) and opens the installer, e.g. after the user
     * set their own name or icon. Nothing is sent to the AI and no new version is recorded.
     */
    fun rebuild(projectId: String) {
        job?.cancel()
        runTimer = StepTimer()
        val project = projectManager.getProject(projectId) ?: return
        mergeBase = null
        rollback = null
        plan = null
        images = emptyList()
        GenLog.i("=== Rebuild: ${project.packageName} v${project.versionCode} (no AI call)")
        _state.value = PipelineState(
            prompt = "Rebuild", appName = project.name, modelName = "—",
            phase = PipelinePhase.BUILDING, progress = 0.35f, stage = "Compiling on this phone…",
            attempt = MAX_ATTEMPTS, maxAttempts = MAX_ATTEMPTS, projectId = projectId, packageName = project.packageName,
            kind = "rebuild", targetVersionCode = project.versionCode,
            log = listOf("Rebuild · ${project.name} v${project.versionCode} (name, icon and permissions from app settings)")
        )
        GenerationService.start(app)
        job = scope.launch {
            try {
                buildGenerated(projectId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                GenLog.w("Rebuild crashed", e)
                fail(FailureKind.BUILD, PipelinePhase.BUILDING, "The build crashed", listOf(GenLog.describe(e)))
            }
        }
    }

    fun history(projectId: String): ProjectHistory = ProjectHistory(projectManager.getProjectDir(projectId))

    private fun versionName(code: Int) = "1.${code - 1}"

    private fun sameFiles(a: List<GeneratedFile>, b: List<GeneratedFile>): Boolean =
        a.sortedBy { it.path }.map { it.path to it.content.trim() } == b.sortedBy { it.path }.map { it.path to it.content.trim() }

    /**
     * A change or revert that failed after writing its sources rolls the project back to the
     * last version that built (sources, versionCode, icon), so the app, "Rebuild" and the next
     * change all start from working code. The failed files stay in memory for "Fix with AI".
     */
    private fun rollBackIfNeeded() {
        val rb = rollback ?: return
        try {
            val p = projectManager.getProject(rb.projectId) ?: return
            val onDisk = SafeSourceWriter.readJavaSources(javaRoot(rb.projectId), p.packageName)
                .filter { !GenerationContract.isProvided(it.path) }
            rb.config?.let { cfg ->
                AppConfigStore(projectManager.getProjectDir(rb.projectId)).update { it.copy(permissions = cfg.permissions, activities = cfg.activities) }
            }
            if (p.versionCode == rb.versionCode && sameFiles(onDisk, rb.files)) return
            writeSources(rb.projectId, p.packageName, rb.files)
            rb.icon?.let { history(rb.projectId).saveIcon(it) }
            projectManager.updateProject(p.copy(versionCode = rb.versionCode, versionName = rb.versionName))
            GenLog.i("Rollback: restored ${rb.files.size} file(s) of v${rb.versionCode} for ${p.packageName} " +
                "(the failed change is kept for Fix with AI)")
        } catch (e: Exception) {
            GenLog.w("Rollback failed", e)
        }
    }

    /** Writes the model's files plus AppForge's UiKit.java into the project's package directory. */
    private fun writeSources(projectId: String, packageName: String, files: List<GeneratedFile>) {
        val kit = UiKitTemplate.files(app, packageName)
        SafeSourceWriter.replaceJavaSources(javaRoot(projectId), packageName,
            files.filter { !GenerationContract.isProvided(it.path) } + kit)
    }

    fun fixWithAi() {
        val st = _state.value ?: return
        val m = model ?: return
        if (!st.canFixWithAi) return
        val attempt = st.attempt + 1
        // The files the errors refer to: the failed (merged) reply when there is one, else what
        // the request started from. For a change the disk was rolled back, so don't read it.
        val files = lastFiles.ifEmpty {
            mergeBase ?: if (st.projectId != null && st.packageName != null)
                SafeSourceWriter.readJavaSources(javaRoot(st.projectId), st.packageName) else emptyList()
        }.filter { !GenerationContract.isProvided(it.path) }
        mergeBase = files.ifEmpty { null }
        val p = plan
        val stepIdx = st.stepIndex
        val request = if (p != null && stepIdx != null && stepIdx >= 0) {
            "${st.originalPrompt?.trim().orEmpty()}\n\nRequested change (being applied in steps):\n${st.prompt.trim()}\n\n" +
                "Current step ${stepIdx + 1} of ${p.steps.size}: ${p.steps[stepIdx].title}\n${p.steps[stepIdx].instructions}"
        } else if (st.kind == "change") {
            "${st.originalPrompt?.trim().orEmpty()}\n\nRequested change (being applied now):\n${st.prompt.trim()}"
        } else st.prompt
        val input = GenerationPrompts.fixInput(request, st.appName, files, st.errors)
        GenLog.i("Fix with AI: attempt $attempt/${st.maxAttempts}${st.stepLabel?.let { " ($it)" } ?: ""}, sending ${st.errors.size} error(s) + ${files.size} file(s), input=${input.length} chars")
        val call = ModelCall(CallKind.CODE, GenerationPrompts.SYSTEM, input,
            optionsFor(request, files.sumOf { it.content.length }, attempt, "fix attempt $attempt"))
        _state.value = st.copy(
            phase = PipelinePhase.GENERATING, progress = 0.05f, failure = null, failedAt = null,
            errors = emptyList(),
            stage = "Sending ${st.errors.size} error(s) back to ${m.displayName}…",
            attempt = attempt,
            log = st.log + "Fix with AI · attempt $attempt of ${st.maxAttempts}"
        )
        launchModelStep(m, call)
    }

    fun retry() {
        val st = _state.value ?: return
        val m = model ?: return
        val call = lastCall ?: return
        if (!st.canRetry) return
        GenLog.i("Retry: repeating the last model request (attempt ${st.attempt}/${st.maxAttempts})")
        _state.value = st.copy(
            phase = PipelinePhase.GENERATING, progress = 0.05f, failure = null, failedAt = null,
            errors = emptyList(), stage = "Retrying…", log = st.log + "Retrying the last request"
        )
        launchModelStep(m, call)
    }

    /** Opens the system installer (the user confirms). Called from a user tap in the UI. */
    fun install() {
        val st = _state.value ?: return
        val id = st.projectId ?: return
        val apk = projectManager.getApkFile(id)
        if (apk?.exists() != true) {
            GenLog.w("Install requested but the APK is missing")
            return
        }
        GenLog.i("Install handoff: opening the system installer for ${st.packageName} (user must confirm)")
        try {
            buildEngine.requestInstall(apk)
        } catch (e: Exception) {
            GenLog.w("Could not open the system installer", e)
            notifier?.notifyReadyToInstall(st.appName, apk)
        }
    }

    fun dismiss() {
        job?.cancel()
        plan = null
        if (_state.value != null) GenLog.i("Pipeline dismissed by the user")
        _state.value = null
    }

    // ------------------------------------------------------------------------------ pipeline

    private fun launchModelStep(m: CodeGenModel, call: ModelCall) {
        job?.cancel()
        lastCall = call
        GenerationService.start(app)
        job = scope.launch {
            try {
                runModelStep(m, call)
            } catch (e: CancellationException) {
                GenLog.i("Pipeline job cancelled")
                throw e
            } catch (e: Throwable) {
                GenLog.w("Pipeline crashed", e)
                fail(FailureKind.MODEL, _state.value?.phase ?: PipelinePhase.GENERATING, "Something went wrong", listOf(GenLog.describe(e)))
            }
        }
    }

    private fun update(block: (PipelineState) -> PipelineState) {
        _state.value?.let { _state.value = block(it) }
    }

    private fun fail(kind: FailureKind, at: PipelinePhase, stage: String, errors: List<String>) {
        GenLog.w("FAILED at ${at.label} ($kind): $stage — ${errors.firstOrNull()?.take(300) ?: ""} [${runTimer.ms()} ms since start]")
        rollBackIfNeeded()
        update {
            it.copy(
                phase = PipelinePhase.FAILED, failure = kind, failedAt = at, stage = stage,
                errors = errors, log = it.log + "Failed: $stage"
            )
        }
        val st = _state.value ?: return
        val p = plan
        val i = st.stepIndex
        if (p != null && i != null && i >= 0 && st.projectId != null) {
            try {
                PlanStore(projectManager.getProjectDir(st.projectId)).save(p.withStep(i) { it.copy(status = "failed") })
                GenLog.i("Plan: step ${i + 1}/${p.steps.size} failed — ${p.doneCount} step(s) kept; Retry/Fix continues here, or Resume later")
            } catch (e: Exception) { GenLog.w("Plan: could not save the failed step", e) }
        }
        if (!AppForegroundGate.isForeground()) notifier?.notifyGenerationFailed(st.appName, st.stepLabel?.let { "$it — $stage" } ?: stage)
    }

    private fun javaRoot(projectId: String): File =
        File(projectManager.getProjectDir(projectId), "src/main/java")

    private suspend fun runModelStep(m: CodeGenModel, call: ModelCall) {
        val input = call.input
        val attempt = _state.value?.attempt ?: 1
        GenLog.i("Model call (${call.kind}${_state.value?.stepLabel?.let { ", $it" } ?: ""}): attempt $attempt/$MAX_ATTEMPTS via ${m.displayName}, " +
            "tier ${call.options.tier}, input=${input.length} chars, images=${call.options.images.size}, cap ${MODEL_TIMEOUT_MS / 1000}s")
        val t = StepTimer()
        val baseStage = _state.value?.stage ?: "Asking ${m.displayName}…"
        val chars = java.util.concurrent.atomic.AtomicInteger(0)
        (m as? StreamingProgress)?.onChars = { n -> chars.set(n) }
        // Live "still working" feedback for the screen and the notification.
        val ticker = scope.launch {
            while (true) {
                delay(1_000)
                val secs = t.ms() / 1000
                val got = chars.get().let { n -> if (n > 0) " · ${"%.1f".format(n / 1000.0)}k chars received" else "" }
                update { if (it.phase == PipelinePhase.GENERATING) it.copy(stage = "$baseStage ${secs}s$got") else it }
            }
        }
        val reply = try { withTimeoutOrNull(MODEL_TIMEOUT_MS) {
            // async + await so the timeout fires even if a blocking socket call ignores cancellation.
            scope.async(Dispatchers.IO) {
                try {
                    m.complete(call.instructions, input, call.options)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    GenLog.w("Model call threw", e)
                    ModelReply.Failed(GenLog.describe(e))
                }
            }.await()
        } } finally {
            ticker.cancel()
            (m as? StreamingProgress)?.onChars = null
        }
        val secs = t.ms() / 1000
        val st0 = _state.value
        val where = st0?.stepLabel ?: if (call.kind == CallKind.PLAN) "Planning" else if (st0?.kind == "change") "The change" else "Writing the app"
        val timedOut = reply == null || (reply is ModelReply.NetworkError && reply.message.contains("timed out"))
        if (timedOut) {
            val got = chars.get()
            GenLog.w("Timeout: $where · ${secs}s · $got chars received · tier ${call.options.tier} · input ${input.length} chars")
            // A big single-shot change that timed out is re-run automatically as small steps.
            if (call.kind == CallKind.CODE && st0?.kind == "change" && plan == null && !autoSplitTried &&
                (st0.stepIndex == null) && mergeBase != null && st0.attempt == 1) {
                autoSplitTried = true
                GenLog.i("Timeout → splitting the change into smaller steps automatically")
                update { it.copy(notices = it.notices + "The single request timed out after ${secs}s ($got characters received), so AppForge split it into smaller steps.") }
                beginPlanningInline(m, "timed out after ${secs}s as one request")
                return
            }
            val suggestion = when {
                plan != null -> "Tap Retry to run this step again — the ${plan?.doneCount ?: 0} finished step(s) are kept."
                call.kind == CallKind.PLAN -> "Tap Retry, or shorten the request."
                st0?.kind == "change" -> "Tap Retry, or split the request into smaller changes (one feature at a time)."
                else -> "Tap Retry, or describe a smaller first version and add features with Change this app."
            }
            val detail = if (reply == null) "no complete reply within ${MODEL_TIMEOUT_MS / 60_000} min" else "the stream went silent for 120 s"
            fail(FailureKind.NETWORK, PipelinePhase.GENERATING, "Timed out: $where",
                listOf("$where: $detail ($got characters received in ${secs}s from ${m.displayName}). $suggestion"))
            return
        }
        when (reply) {
            null -> Unit
            is ModelReply.AuthRequired -> fail(FailureKind.AUTH, PipelinePhase.GENERATING, "Sign-in needed", listOf(reply.message))
            is ModelReply.NetworkError -> fail(FailureKind.NETWORK, PipelinePhase.GENERATING, "Network problem",
                listOf("$where: ${reply.message}"))
            is ModelReply.Failed -> fail(FailureKind.MODEL, PipelinePhase.GENERATING, "The AI request failed", listOf("$where: ${reply.message}"))
            is ModelReply.Text -> {
                GenLog.i("Model replied: ${reply.text.length} chars in ${t.ms()} ms (model ${reply.model ?: m.displayName})")
                reply.notices.forEach { GenLog.w("Notice: $it") }
                update { it.copy(log = it.log + "Model replied (${reply.text.length} chars in ${secs}s)",
                    notices = it.notices + reply.notices,
                    modelChoice = reply.model?.let { mm -> "$mm · ${call.options.tier.name.lowercase()} (${call.options.reason})" } ?: it.modelChoice) }
                if (call.kind == CallKind.PLAN) onPlanReply(m, reply.text) else validateWriteAndBuild(reply.text)
            }
        }
    }

    /** Planning from inside a running model step (after a timeout): same coroutine, no new job. */
    private suspend fun beginPlanningInline(m: CodeGenModel, reason: String) {
        val st = _state.value ?: return
        val files = mergeBase ?: return
        GenLog.i("Plan: splitting the change into steps ($reason) → planning call")
        update {
            it.copy(stepIndex = -1, stepCount = 0, stepTitle = null, phase = PipelinePhase.GENERATING, progress = 0.05f,
                stage = "Planning the change in small steps…", log = it.log + "Splitting the change into steps ($reason)")
        }
        val call = ModelCall(CallKind.PLAN, PlanPrompts.PLANNER_SYSTEM, PlanPrompts.plannerInput(st.prompt, st.appName, files),
            optionsFor(st.prompt, 0, 1, "planning", forceTier = ModelTier.FAST))
        lastCall = call
        runModelStep(m, call)
    }

    private suspend fun validateWriteAndBuild(replyText: String) {
        update { it.copy(phase = PipelinePhase.VALIDATING, progress = 0.25f, stage = "Checking the generated files…") }
        val parsed = GenerationContract.parse(replyText)
        if (parsed is ParseResult.Invalid) {
            GenLog.w("JSON parse failed: ${parsed.errors.joinToString("; ").take(300)}")
            fail(FailureKind.VALIDATION, PipelinePhase.VALIDATING, "The AI reply was not in the expected format", parsed.errors)
            return
        }
        val reply = (parsed as ParseResult.Ok).app
        GenLog.i("JSON parsed: appName='${reply.appName.take(40)}', ${reply.files.size} complete file(s)" +
            (if (reply.files.isEmpty()) "" else ": " + reply.files.joinToString { "${it.path.take(60)}(${it.content.length})" }) +
            (if (reply.edits.isEmpty()) "" else "; edits: " + reply.edits.joinToString { "${it.path.take(60)}×${it.edits.size}" }) +
            (if (reply.deletes.isEmpty()) "" else "; deletes: " + reply.deletes.joinToString { it.take(60) }))
        val st = _state.value ?: return

        // A change or a fix may send only the files it changes: merge them with the rest.
        val base = mergeBase
        val parsedApp = if (base == null) {
            if (reply.isPartial) {
                fail(FailureKind.VALIDATION, PipelinePhase.VALIDATING, "The AI reply was not in the expected format",
                    listOf("This is a new app, so every file must be sent complete as \"content\" (no \"edits\" or \"delete\")."))
                return
            }
            reply
        } else {
            val merged = GenerationContract.merge(base, reply)
            GenLog.i("Merge: ${merged.summary()} → ${merged.files.size} file(s)")
            merged.errors.take(5).forEach { GenLog.w("  merge error: ${it.take(200)}") }
            update { it.copy(log = it.log + "Merged the reply: ${merged.summary()}") }
            if (!merged.isOk) {
                lastFiles = base
                fail(FailureKind.VALIDATION, PipelinePhase.VALIDATING, "The AI's edits could not be applied", merged.errors)
                return
            }
            reply.copy(files = merged.files, edits = emptyList(), deletes = emptyList())
        }

        val autoName = GenerationContract.sanitizeAppName(parsedApp.appName, st.prompt)
        // The user's own name always wins over the AI's (at creation and for every later change).
        val appName = if (st.projectId == null) newAppOptions?.name ?: autoName else st.appName
        val packageName = st.packageName ?: withContext(Dispatchers.IO) {
            val taken = projectManager.listProjects().map { it.packageName }.toSet()
            GenerationContract.derivePackageName(appName, taken)
        }
        val validation = GenerationContract.validate(parsedApp, packageName)
        lastFiles = validation.files
        GenLog.i("Validation: valid=${validation.isValid}, files=${validation.files.size}, warnings=${validation.warnings.size}, errors=${validation.errors.size}, package=$packageName")
        validation.errors.take(5).forEach { GenLog.w("  validation error: ${it.take(200)}") }
        validation.warnings.take(5).forEach { GenLog.i("  validation warning: ${it.take(200)}") }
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
        // Permissions (allowlist only) and extra activities: declared in the JSON, checked here,
        // written to the manifest by the build engine.
        val current = st.projectId?.let { AppConfigStore(projectManager.getProjectDir(it)).load() }
        val caps = GenerationContract.capabilities(parsedApp, validation.files, current?.permissions.orEmpty(), current?.activities.orEmpty())
        GenLog.i("Capabilities: permissions=${caps.permissions} activities=${caps.activities} errors=${caps.errors.size} warnings=${caps.warnings.size}")
        caps.warnings.forEach { GenLog.i("  capability warning: ${it.take(200)}") }
        if (caps.errors.isNotEmpty()) {
            caps.errors.take(5).forEach { GenLog.w("  capability error: ${it.take(200)}") }
            fail(FailureKind.VALIDATION, PipelinePhase.VALIDATING, "The app asked for something AppForge doesn't allow", caps.errors)
            return
        }
        if (caps.permissions.isNotEmpty() || caps.activities.isNotEmpty())
            update { it.copy(log = it.log + "Permissions: ${caps.permissions.joinToString().ifEmpty { "none" }} · extra activities: ${caps.activities.joinToString().ifEmpty { "none" }}") }

        val t = StepTimer()
        val target = st.targetVersionCode
        val projectId = try {
            withContext(Dispatchers.IO) {
                val id = st.projectId ?: projectManager.createProject(appName, packageName).id
                writeSources(id, packageName, validation.files)
                val cfgStore = AppConfigStore(projectManager.getProjectDir(id))
                val opts = newAppOptions
                cfgStore.update { c ->
                    c.copy(permissions = caps.permissions, activities = caps.activities,
                        nameOverride = if (st.projectId == null) opts?.name else c.nameOverride,
                        autoName = if (st.projectId == null) autoName else c.autoName)
                }
                if (st.projectId == null && opts?.iconPng != null) {
                    cfgStore.setCustomIcon(opts.iconPng)
                    GenLog.i("Custom icon saved (${opts.iconPng.size / 1024} KB); the AI's icon spec is kept for 'Back to auto'")
                }
                // Icon: the model's spec when it sent one, else keep the current one, else derive one.
                val hist = history(id)
                val icon = IconSpec.fromModel(parsedApp.icon, appName)
                if (icon != null) hist.saveIcon(icon) else if (hist.icon() == null) hist.saveIcon(IconSpec.fallback(appName))
                val p = projectManager.getProject(id)!!
                projectManager.updateProject(p.copy(
                    versionCode = target, versionName = versionName(target),
                    description = if (st.kind == "create") st.prompt else p.description
                ))
                GenLog.i("Project ${id.take(8)}: package=$packageName versionCode=$target icon=${hist.icon()?.let { "'${it.glyph}' ${it.background}→${it.background2 ?: "-"}" }}")
                id
            }
        } catch (e: Exception) {
            GenLog.w("Writing generated sources failed", e)
            fail(FailureKind.VALIDATION, PipelinePhase.VALIDATING, "Could not write the files", listOf(e.message ?: "I/O error"))
            return
        }
        GenLog.i("Wrote ${validation.files.size} file(s) to project ${projectId.take(8)} in ${t.ms()} ms")
        update {
            it.copy(
                projectId = projectId, phase = PipelinePhase.BUILDING, progress = 0.35f,
                stage = "Compiling on this phone…", log = it.log + "Wrote ${validation.files.size} file(s) to $packageName"
            )
        }
        buildGenerated(projectId)
    }

    private suspend fun buildGenerated(projectId: String) {
        val name = _state.value?.appName ?: "App"
        var stepBuilt = false
        val buildTimer = StepTimer()
        var stageTimer = StepTimer()
        var currentStage: BuildStage? = null
        GenLog.i("Build: start (ECJ → D8 → package → sign)")
        try {
            buildEngine.build(BuildRequest(projectId)).collect { event ->
                when (event) {
                    is BuildEvent.Started -> GenLog.i("Build: started")
                    is BuildEvent.Progress -> {
                        val stage = event.progress.stage
                        if (stage != currentStage) {
                            currentStage?.let { GenLog.i("Build: ${it.name} done in ${stageTimer.ms()} ms") }
                            GenLog.i("Build: ${stage.name} start")
                            currentStage = stage
                            stageTimer = StepTimer()
                        }
                        val label = stageName(stage)
                        update {
                            it.copy(
                                progress = 0.35f + 0.55f * event.progress.progress,
                                stage = label,
                                log = if (it.log.lastOrNull() == label) it.log else it.log + label
                            )
                        }
                    }
                    is BuildEvent.Completed -> {
                        currentStage?.let { GenLog.i("Build: ${it.name} done in ${stageTimer.ms()} ms") }
                        projectManager.updateBuildResult(projectId, event.result)
                        val errors = event.result.diagnostics.filter { d -> d.severity == DiagnosticSeverity.ERROR }
                        GenLog.i("Build: completed success=${event.result.success}, errors=${errors.size}, apk=${event.result.apkSizeBytes ?: 0} bytes, ${buildTimer.ms()} ms")
                        if (event.result.success && isIntermediateStep()) {
                            stepBuilt = true
                        } else if (event.result.success) {
                            if (plan != null) {
                                plan?.let { p -> _state.value?.stepIndex?.let { i -> GenLog.i("Plan step ${i + 1}/${p.steps.size} done in ${stepTimer.ms() / 1000}s — all steps complete") } }
                                PlanStore(projectManager.getProjectDir(projectId)).clear()
                                plan = null
                            }
                            rollback = null
                            mergeBase = null
                            if (_state.value?.kind != "rebuild") recordVersion(projectId)
                            update {
                                it.copy(
                                    phase = PipelinePhase.INSTALLING, progress = 1f, apkReady = true,
                                    stage = if (it.isUpdate) "Confirm the update (v${it.targetVersionCode}) in Android's dialog" else "Confirm the install in Android's dialog",
                                    log = it.log + "Build succeeded (${event.result.apkSizeBytes ?: 0} bytes). Opening the system installer…"
                                )
                            }
                            handOffInstall(projectId, name)
                        } else {
                            val messages = errors.map { d -> d.message }.ifEmpty { listOf("The build failed without compiler output.") }
                            messages.take(3).forEach { GenLog.w("  compiler: ${it.lines().firstOrNull()?.take(200)} …") }
                            fail(FailureKind.BUILD, PipelinePhase.BUILDING, "The build failed (${messages.size} error(s))", messages)
                        }
                    }
                    is BuildEvent.Failed -> {
                        GenLog.w("Build: engine failure ${event.error.toString().take(300)}")
                        fail(FailureKind.BUILD, PipelinePhase.BUILDING, "The build crashed", listOf(event.error.toString()))
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            GenLog.w("Build crashed", e)
            fail(FailureKind.BUILD, PipelinePhase.BUILDING, "The build crashed", listOf(e.message ?: e.javaClass.simpleName))
            return
        }
        if (stepBuilt) completeStep(projectId)
    }

    private fun recordVersion(projectId: String) {
        val st = _state.value ?: return
        try {
            val p = projectManager.getProject(projectId) ?: return
            val hist = history(projectId)
            val files = SafeSourceWriter.readJavaSources(javaRoot(projectId), p.packageName)
            hist.record(AppVersion(p.versionCode, System.currentTimeMillis(), st.kind, st.prompt, p.name, icon = hist.icon()), files)
            GenLog.i("History: recorded v${p.versionCode} (${st.kind}) for ${p.packageName}; ${hist.list().size} version(s)")
        } catch (e: Exception) {
            GenLog.w("History: could not record the version", e)
        }
    }

    /** Foreground: open the system installer now. Background: post "Ready to install — tap". */
    private fun handOffInstall(projectId: String, name: String) {
        val apk = projectManager.getApkFile(projectId) ?: return
        if (AppForegroundGate.isForeground()) {
            GenLog.i("Install handoff: app in foreground → opening the system installer (user confirms) [total ${runTimer.ms()} ms]")
            try {
                buildEngine.requestInstall(apk)
                return
            } catch (e: Exception) {
                GenLog.w("Could not open the system installer; posting a notification instead", e)
            }
        } else {
            GenLog.i("Install handoff: app in background → 'Ready to install' notification (tap opens the system installer) [total ${runTimer.ms()} ms]")
        }
        notifier?.notifyReadyToInstall(name, apk)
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
}
