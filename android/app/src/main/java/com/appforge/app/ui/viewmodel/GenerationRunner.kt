package com.appforge.app.ui.viewmodel

import android.app.Application
import android.content.Context
import com.appforge.app.AppForgeApplication
import com.appforge.app.ai.generation.CodeGenModel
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
    private var lastModelInput: String? = null
    private var lastFiles: List<GeneratedFile> = emptyList()
    /**
     * Files the next reply is applied to (a change or a fix may send only what it changes).
     * null for a brand-new app, whose reply must contain every file.
     */
    private var mergeBase: List<GeneratedFile>? = null
    /** Project metadata before a change/revert wrote anything, to roll back to on failure. */
    private var rollback: Rollback? = null

    private data class Rollback(val projectId: String, val versionCode: Int, val versionName: String,
                                val files: List<GeneratedFile>, val icon: IconSpec?)
    private var runTimer = StepTimer()

    // ---------------------------------------------------------------------------------- API

    fun start(prompt: String, model: CodeGenModel?) {
        job?.cancel()
        lastFiles = emptyList()
        mergeBase = null
        rollback = null
        runTimer = StepTimer()
        val name = GenerationContract.sanitizeAppName("", prompt)
        GenLog.i("=== Generation start: prompt=${prompt.length} chars, provider=${model?.displayName ?: "none"}, name='$name'")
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
        val input = GenerationPrompts.initialInput(prompt)
        lastModelInput = input
        launchModelStep(model, input)
    }

    /**
     * "Change this app": sends the change request + the app's current sources, original prompt,
     * change history and icon to the model; the reply is validated and rebuilt with the SAME
     * package name and signing key and a higher versionCode, so it installs as an update.
     */
    fun startChange(projectId: String, changeRequest: String, model: CodeGenModel?) {
        job?.cancel()
        lastFiles = emptyList()
        runTimer = StepTimer()
        val project = projectManager.getProject(projectId) ?: run {
            GenLog.w("Change: project ${projectId.take(8)} not found")
            return
        }
        mergeBase = null
        rollback = null
        val history = history(projectId)
        val onDisk = SafeSourceWriter.readJavaSources(javaRoot(projectId), project.packageName)
            .filter { it.path != GenerationContract.UI_KIT_FILE }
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
        rollback = Rollback(projectId, project.versionCode, project.versionName, files, history.icon())
        _state.value = base
        val input = GenerationPrompts.editInput(original, project.name, history.changePrompts(), files, icon, changeRequest)
        GenLog.i("Change: model input ${input.length} chars (${files.size} file(s), " +
            "${files.sumOf { it.content.length }} chars of source; the reply may send only changed files)")
        lastModelInput = input
        launchModelStep(model, input)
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
                .filter { it.path != GenerationContract.UI_KIT_FILE }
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
        val kit = UiKitTemplate.file(app, packageName)
        SafeSourceWriter.replaceJavaSources(javaRoot(projectId), packageName,
            files.filter { it.path != GenerationContract.UI_KIT_FILE } + kit)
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
        }.filter { it.path != GenerationContract.UI_KIT_FILE }
        mergeBase = files.ifEmpty { null }
        val request = if (st.kind == "change") {
            "${st.originalPrompt?.trim().orEmpty()}\n\nRequested change (being applied now):\n${st.prompt.trim()}"
        } else st.prompt
        val input = GenerationPrompts.fixInput(request, st.appName, files, st.errors)
        GenLog.i("Fix with AI: attempt $attempt/${st.maxAttempts}, sending ${st.errors.size} error(s) + ${files.size} file(s), input=${input.length} chars")
        lastModelInput = input
        _state.value = st.copy(
            phase = PipelinePhase.GENERATING, progress = 0.05f, failure = null, failedAt = null,
            errors = emptyList(),
            stage = "Sending ${st.errors.size} error(s) back to ${m.displayName}…",
            attempt = attempt,
            log = st.log + "Fix with AI · attempt $attempt of ${st.maxAttempts}"
        )
        launchModelStep(m, input)
    }

    fun retry() {
        val st = _state.value ?: return
        val m = model ?: return
        val input = lastModelInput ?: return
        if (!st.canRetry) return
        GenLog.i("Retry: repeating the last model request (attempt ${st.attempt}/${st.maxAttempts})")
        _state.value = st.copy(
            phase = PipelinePhase.GENERATING, progress = 0.05f, failure = null, failedAt = null,
            errors = emptyList(), stage = "Retrying…", log = st.log + "Retrying the last request"
        )
        launchModelStep(m, input)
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
        if (_state.value != null) GenLog.i("Pipeline dismissed by the user")
        _state.value = null
    }

    // ------------------------------------------------------------------------------ pipeline

    private fun launchModelStep(m: CodeGenModel, input: String) {
        job?.cancel()
        GenerationService.start(app)
        job = scope.launch {
            try {
                runModelStep(m, input)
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
        if (!AppForegroundGate.isForeground()) notifier?.notifyGenerationFailed(st.appName, stage)
    }

    private fun javaRoot(projectId: String): File =
        File(projectManager.getProjectDir(projectId), "src/main/java")

    private suspend fun runModelStep(m: CodeGenModel, input: String) {
        val attempt = _state.value?.attempt ?: 1
        GenLog.i("Model call: attempt $attempt/$MAX_ATTEMPTS via ${m.displayName}, input=${input.length} chars, cap ${MODEL_TIMEOUT_MS / 1000}s")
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
                    m.complete(GenerationPrompts.SYSTEM, input)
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
        when (reply) {
            null -> fail(
                FailureKind.NETWORK, PipelinePhase.GENERATING, "The AI took too long",
                listOf("No complete reply from ${m.displayName} within ${MODEL_TIMEOUT_MS / 60_000} minutes " +
                    "(${chars.get()} characters received). Try again, or ask for a smaller change.")
            )
            is ModelReply.AuthRequired -> fail(FailureKind.AUTH, PipelinePhase.GENERATING, "Sign-in needed", listOf(reply.message))
            is ModelReply.NetworkError -> fail(FailureKind.NETWORK, PipelinePhase.GENERATING, "Network problem", listOf(reply.message))
            is ModelReply.Failed -> fail(FailureKind.MODEL, PipelinePhase.GENERATING, "The AI request failed", listOf(reply.message))
            is ModelReply.Text -> {
                GenLog.i("Model replied: ${reply.text.length} chars in ${t.ms()} ms")
                update { it.copy(log = it.log + "Model replied (${reply.text.length} chars)") }
                validateWriteAndBuild(reply.text)
            }
        }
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

        val appName = if (st.projectId == null) GenerationContract.sanitizeAppName(parsedApp.appName, st.prompt) else st.appName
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

        val t = StepTimer()
        val target = st.targetVersionCode
        val projectId = try {
            withContext(Dispatchers.IO) {
                val id = st.projectId ?: projectManager.createProject(appName, packageName).id
                writeSources(id, packageName, validation.files)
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
                        if (event.result.success) {
                            rollback = null
                            mergeBase = null
                            recordVersion(projectId)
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
        }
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
