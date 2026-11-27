package com.appforge.app.ai.agent

import android.util.Log
import com.appforge.app.ai.provider.*
import com.appforge.app.ai.tools.AgentTools
import com.appforge.app.ai.tools.IToolExecutor
import com.appforge.app.ai.tools.ToolResult
import kotlinx.coroutines.flow.*

/**
 * Build repair agent using a state machine pattern.
 * 
 * Automatically attempts to fix build errors by:
 * 1. Analyzing error messages
 * 2. Generating fixes via AI
 * 3. Applying fixes and rebuilding
 * 4. Repeating until success or retry limit
 * 
 * All repair attempts are logged for debugging.
 */
class BuildRepairAgent(
    private val provider: AiProvider,
    private val toolExecutor: IToolExecutor,
    private val config: BuildRepairConfig = BuildRepairConfig()
) {
    companion object {
        private const val TAG = "BuildRepairAgent"
    }
    
    private val repairHistory = mutableListOf<RepairAttempt>()
    
    /**
     * Attempt to repair a failed build.
     * Returns a flow of repair events for UI updates.
     */
    fun repair(
        projectId: String,
        buildId: String,
        initialErrors: List<BuildError>
    ): Flow<RepairEvent> = flow {
        
        emit(RepairEvent.Started(projectId, buildId))
        
        var currentErrors = initialErrors
        var attempt = 0
        var state: RepairState = RepairState.Analyzing
        
        while (attempt < config.maxRetries && currentErrors.isNotEmpty()) {
            attempt++
            Log.d(TAG, "Repair attempt $attempt/${config.maxRetries}")
            emit(RepairEvent.AttemptStarted(attempt, config.maxRetries))
            
            val attemptRecord = RepairAttempt(
                attempt = attempt,
                timestamp = System.currentTimeMillis(),
                errors = currentErrors
            )
            
            try {
                // State: Analyzing
                state = RepairState.Analyzing
                emit(RepairEvent.StateChanged(state))
                
                val analysis = analyzeErrors(currentErrors)
                attemptRecord.analysis = analysis
                emit(RepairEvent.AnalysisComplete(analysis))
                
                // State: Generating Fix
                state = RepairState.GeneratingFix
                emit(RepairEvent.StateChanged(state))
                
                val fixes = generateFixes(projectId, currentErrors, analysis)
                attemptRecord.proposedFixes = fixes
                emit(RepairEvent.FixesGenerated(fixes))
                
                if (fixes.isEmpty()) {
                    emit(RepairEvent.NoFixFound("AI could not determine a fix"))
                    break
                }
                
                // State: Applying Fix
                state = RepairState.ApplyingFix
                emit(RepairEvent.StateChanged(state))
                
                for (fix in fixes) {
                    val result = applyFix(projectId, fix)
                    attemptRecord.appliedFixes.add(fix to result)
                    
                    if (result is ToolResult.Error) {
                        emit(RepairEvent.FixFailed(fix, result.message))
                    } else {
                        emit(RepairEvent.FixApplied(fix))
                    }
                }
                
                // State: Rebuilding
                state = RepairState.Rebuilding
                emit(RepairEvent.StateChanged(state))
                
                val buildResult = rebuild(projectId)
                attemptRecord.buildResult = buildResult
                
                when (buildResult) {
                    is BuildAttemptResult.Success -> {
                        state = RepairState.Success
                        emit(RepairEvent.StateChanged(state))
                        emit(RepairEvent.RepairSucceeded(attempt))
                        repairHistory.add(attemptRecord)
                        return@flow
                    }
                    is BuildAttemptResult.Failed -> {
                        currentErrors = buildResult.errors
                        emit(RepairEvent.RebuildFailed(buildResult.errors))
                    }
                    is BuildAttemptResult.Error -> {
                        emit(RepairEvent.BuildErrorOccurred(buildResult.message))
                        break
                    }
                }
                
            } catch (e: Exception) {
                Log.e(TAG, "Repair attempt $attempt failed", e)
                attemptRecord.error = e.message
                emit(RepairEvent.AttemptError(attempt, e.message ?: "Unknown error"))
            }
            
            repairHistory.add(attemptRecord)
        }
        
        // If we get here, repair failed
        state = RepairState.Failed
        emit(RepairEvent.StateChanged(state))
        emit(RepairEvent.RepairFailed(attempt, currentErrors))
        
    }.catch { e ->
        Log.e(TAG, "Repair flow error", e)
        emit(RepairEvent.RepairFailed(0, emptyList()))
    }
    
    /**
     * Analyze build errors to understand the problem.
     */
    private suspend fun analyzeErrors(errors: List<BuildError>): String {
        val errorText = errors.joinToString("\n") { 
            "${it.file}:${it.line}: ${it.message}" 
        }
        
        val messages = listOf(
            ChatMessage(
                role = MessageRole.SYSTEM,
                content = """You are a build error analyzer for Android apps. 
                    |Analyze the following build errors and provide a brief summary of:
                    |1. What went wrong
                    |2. The likely root cause
                    |3. How to fix it
                    |Be concise - max 3 sentences.""".trimMargin()
            ),
            ChatMessage(
                role = MessageRole.USER,
                content = "Analyze these build errors:\n$errorText"
            )
        )
        
        val response = StringBuilder()
        provider.chat(messages, emptyList()).collect { event ->
            when (event) {
                is ChatResponse.TextDelta -> response.append(event.content)
                is ChatResponse.TextComplete -> response.clear().append(event.content)
                else -> {}
            }
        }
        
        return response.toString()
    }
    
    /**
     * Generate fixes for the build errors using AI with tools.
     */
    private suspend fun generateFixes(
        projectId: String,
        errors: List<BuildError>,
        analysis: String
    ): List<ProposedFix> {
        val errorText = errors.joinToString("\n") { 
            "${it.file}:${it.line}: ${it.message}" 
        }
        
        val messages = listOf(
            ChatMessage(
                role = MessageRole.SYSTEM,
                content = """You are a build repair agent for Android apps.
                    |You have tools to read and modify project files.
                    |
                    |Your task: Fix the build errors by modifying the source files.
                    |
                    |Rules:
                    |1. First read the relevant files to understand the context
                    |2. Use file.patch for small changes, file.write for larger rewrites
                    |3. Only modify what's necessary to fix the error
                    |4. Do not add unnecessary code or comments
                    |
                    |Project ID: $projectId""".trimMargin()
            ),
            ChatMessage(
                role = MessageRole.USER,
                content = """Fix these build errors:
                    |
                    |$errorText
                    |
                    |Analysis: $analysis
                    |
                    |Use the file tools to fix these errors.""".trimMargin()
            )
        )
        
        val fixes = mutableListOf<ProposedFix>()
        
        provider.chat(messages, AgentTools.allTools).collect { event ->
            when (event) {
                is ChatResponse.ToolCallRequest -> {
                    val toolCall = event.toolCall
                    if (toolCall.name in listOf("file.write", "file.patch")) {
                        fixes.add(ProposedFix(
                            toolName = toolCall.name,
                            path = toolCall.arguments["path"] as? String ?: "",
                            description = when (toolCall.name) {
                                "file.patch" -> "Patch ${toolCall.arguments["path"]}"
                                "file.write" -> "Write ${toolCall.arguments["path"]}"
                                else -> toolCall.name
                            },
                            toolCall = toolCall
                        ))
                    }
                }
                else -> {}
            }
        }
        
        return fixes
    }
    
    /**
     * Apply a proposed fix.
     */
    private suspend fun applyFix(projectId: String, fix: ProposedFix): ToolResult {
        return toolExecutor.execute(fix.toolCall)
    }
    
    /**
     * Rebuild the project after applying fixes.
     */
    private suspend fun rebuild(projectId: String): BuildAttemptResult {
        // Start build
        val startResult = toolExecutor.execute(ToolCall(
            id = "rebuild",
            name = "build.start",
            arguments = mapOf("projectId" to projectId)
        ))
        
        if (startResult is ToolResult.Error) {
            return BuildAttemptResult.Error(startResult.message)
        }
        
        val buildId = ((startResult as ToolResult.Success).data as Map<*, *>)["buildId"] as String
        
        // Poll for completion
        var status = "running"
        var attempts = 0
        while (status == "running" && attempts < 60) {
            kotlinx.coroutines.delay(1000)
            attempts++
            
            val statusResult = toolExecutor.execute(ToolCall(
                id = "status",
                name = "build.status",
                arguments = mapOf("buildId" to buildId)
            ))
            
            if (statusResult is ToolResult.Success) {
                status = (statusResult.data as Map<*, *>)["status"] as String
            }
        }
        
        return when (status) {
            "success" -> BuildAttemptResult.Success
            "failed" -> {
                val errorsResult = toolExecutor.execute(ToolCall(
                    id = "errors",
                    name = "build.errors",
                    arguments = mapOf("buildId" to buildId)
                ))
                
                val errors = if (errorsResult is ToolResult.Success) {
                    @Suppress("UNCHECKED_CAST")
                    (errorsResult.data as Map<String, Any>)["errors"] as? List<Map<String, Any?>>
                        ?: emptyList()
                } else {
                    emptyList()
                }
                
                BuildAttemptResult.Failed(errors.map { 
                    BuildError(
                        message = it["message"] as? String ?: "Unknown error",
                        file = it["file"] as? String,
                        line = it["line"] as? Int
                    )
                })
            }
            else -> BuildAttemptResult.Error("Build timed out or unknown status: $status")
        }
    }
    
    /**
     * Get the repair history for debugging.
     */
    fun getRepairHistory(): List<RepairAttempt> = repairHistory.toList()
}

/** Configuration for the build repair agent */
data class BuildRepairConfig(
    val maxRetries: Int = 3,
    val enableLogging: Boolean = true
)

/** States in the repair state machine */
enum class RepairState {
    Analyzing,
    GeneratingFix,
    ApplyingFix,
    Rebuilding,
    Success,
    Failed
}

/** Events emitted during repair */
sealed class RepairEvent {
    data class Started(val projectId: String, val buildId: String) : RepairEvent()
    data class AttemptStarted(val attempt: Int, val maxAttempts: Int) : RepairEvent()
    data class StateChanged(val state: RepairState) : RepairEvent()
    data class AnalysisComplete(val analysis: String) : RepairEvent()
    data class FixesGenerated(val fixes: List<ProposedFix>) : RepairEvent()
    data class FixApplied(val fix: ProposedFix) : RepairEvent()
    data class FixFailed(val fix: ProposedFix, val error: String) : RepairEvent()
    data class NoFixFound(val reason: String) : RepairEvent()
    data class RebuildFailed(val errors: List<BuildError>) : RepairEvent()
    data class BuildErrorOccurred(val message: String) : RepairEvent()
    data class AttemptError(val attempt: Int, val error: String) : RepairEvent()
    data class RepairSucceeded(val attempts: Int) : RepairEvent()
    data class RepairFailed(val attempts: Int, val remainingErrors: List<BuildError>) : RepairEvent()
}

/** A build error */
data class BuildError(
    val message: String,
    val file: String? = null,
    val line: Int? = null
)

/** A proposed fix from the AI */
data class ProposedFix(
    val toolName: String,
    val path: String,
    val description: String,
    val toolCall: ToolCall
)

/** Result of a build attempt */
sealed class BuildAttemptResult {
    object Success : BuildAttemptResult()
    data class Failed(val errors: List<BuildError>) : BuildAttemptResult()
    data class Error(val message: String) : BuildAttemptResult()
}

/** Record of a repair attempt for logging */
data class RepairAttempt(
    val attempt: Int,
    val timestamp: Long,
    val errors: List<BuildError>,
    var analysis: String? = null,
    var proposedFixes: List<ProposedFix>? = null,
    val appliedFixes: MutableList<Pair<ProposedFix, ToolResult>> = mutableListOf(),
    var buildResult: BuildAttemptResult? = null,
    var error: String? = null
)
